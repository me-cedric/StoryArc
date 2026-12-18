package app.storyarc

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import app.storyarc.core.model.Publication
import app.storyarc.core.model.ReadingProgress
import app.storyarc.core.persistence.PlaybackPreferences
import app.storyarc.core.persistence.ProgressStore
import app.storyarc.core.playback.Audiobook
import app.storyarc.core.playback.PlaybackHost
import app.storyarc.core.playback.PlaybackPart
import app.storyarc.core.playback.PlaybackPosition
import app.storyarc.core.playback.PlaybackSpeed
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Keeping a listener's place, so closing an audiobook does not lose it.
 *
 * `PlaybackHost` publishes a position and offers a hook for writing one down; until now
 * nothing set the hook, so a book closed at chapter four opened at chapter one. This is
 * what fills it in, and the one place a `ProgressStore` and a `PlaybackHost` meet.
 *
 * **Written while playing, not only on leaving.** ADR-0006 makes the local store
 * authoritative and `ReaderViewModel` writes a page on every turn for the same reason: an
 * app killed in the background is the normal way a phone closes one, and a position that
 * only travelled on a clean exit would be the walk home lost.
 *
 * **A book has no page turns, so `audio-playback` names the moments instead.** A pause, a
 * jump the listener chose, the app leaving the foreground, the end of the session — and the
 * tick below as the floor under all of them, for the process that dies mid-play with no
 * event at all. Every one of those reads the player, never a published report: see
 * `PlaybackCentre.recordReached`, which this used to work around by building a position out
 * of `PlaybackHost.nowPlaying` — a snapshot that only moves when the player raises a
 * callback, so a book playing through one long file wrote the offset it started at.
 */
internal object PlayingBook {

    /** The floor: how long a playing book may go with no other moment to write at. */
    private const val TICK_MILLIS = 15_000L

    /** Where the player's own picture of a book is written for the session to load. */
    private const val ARTWORK_DIR = "player-artwork"

    /**
     * A scope as long as the process, not as long as a screen.
     *
     * An activity's `lifecycleScope` ends when the activity does, and the whole point of
     * this player is that the audio outlives every screen — so a writer tied to one would
     * stop writing at exactly the moment a listener has put the phone in their pocket, and
     * would drop the final position when the book ended.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Every book started in this process, by id, so a displaced one still has its position written. */
    private val started = mutableMapOf<String, Publication>()

    private val _following = MutableStateFlow<Publication?>(null)

    /**
     * The publication being played, as the library knows it — or null.
     *
     * What the full player draws its artwork and its format from. `PlaybackHost.nowPlaying`
     * carries an id and a title and nothing more, because `:core:playback` has no business
     * knowing what a `Publication` is; this is the app's half of the answer. Set when a book
     * is started here, and **cleared when the host lets the session go** — the book ran out,
     * the listener stopped it, or another one displaced it — so a second book cannot start
     * under the first's cover. A book the system put back on the air after the process died
     * was started by nothing here, and is answered with null rather than with whatever played
     * last.
     */
    val following: StateFlow<Publication?> = _following.asStateFlow()

    private val _lastPlayed = MutableStateFlow<Publication?>(null)

    /**
     * The publication most recently started here, kept past the teardown that clears
     * [following].
     *
     * `collections-and-reading-lists` task 7.2: the end of an audiobook offers what comes
     * next, the way the paged reader's own end screen does — and the offer needs to know
     * which publication to ask the library's `next` about, after [following] has already
     * gone back to null. Set wherever [following] is, and never cleared on its own: a
     * listener who stopped the book, or let it run out, should still be offered a sequel
     * on the screen that is standing where the player was. Cleared only when a second book
     * starts, so a stale answer is never offered as the first book's.
     */
    val lastPlayed: StateFlow<Publication?> = _lastPlayed.asStateFlow()

    private val _damagedEnd = MutableStateFlow<DamagedEnd?>(null)

    /**
     * The book whose last part failed, while the finished screen is the place the listener
     * decides about it. `close-the-audited-gaps` 23.6, owner answer O21: its position stays at
     * the failed part and it is not recorded as finished, so [markDamagedEndFinished] is the
     * listener's own say. Cleared when the next book starts.
     */
    val damagedEnd: StateFlow<DamagedEnd?> = _damagedEnd.asStateFlow()

    /** Where a chosen speed goes, and where the next book's comes from. */
    private var preferences: PlaybackPreferences? = null

    /** Where the listener's own "Mark as finished" is written. */
    private var store: ProgressStore? = null

    /**
     * Told after each saved position, for a server that wants it. The app sets it once; a book
     * the server does not know about is ignored there.
     */
    var afterSave: (suspend (publicationId: String, ReadingProgress) -> Unit)? = null

    private var ticker: Job? = null

    /** Watches the host for the moment it lets this publication's session go. */
    private var watcher: Job? = null

    /**
     * Starts a book, from where the listener left it.
     *
     * The store is read before the audio is prepared, because a seek after the first sound
     * is a listener hearing four seconds of the wrong chapter.
     *
     * @param from where to start, when the listener chose a chapter rather than resuming.
     *   Null means the saved place, which is what tapping the cover means. The saved place is
     *   read and not written either way — choosing a chapter moves the audio, and the writer
     *   below records where it goes at the next moment it writes at.
     */
    fun play(
        context: Context,
        publication: Publication,
        book: Audiobook,
        store: ProgressStore,
        speeds: PlaybackPreferences,
        chapterWord: String,
        from: PlaybackPosition? = null,
    ) {
        follow(publication, store)
        preferences = speeds
        scope.launch {
            val record = store.progress(publication.identity)
            PlaybackHost.start(
                context = context,
                book = book,
                from = from
                    ?: ListenedPosition.resume(record?.position, record?.isFinished == true),
                speed = PlaybackSpeed.of(speeds.speed(publication.id, publication.series)),
                chapterWord = chapterWord,
            )
        }
    }

    /**
     * Changes the speed, and remembers it.
     *
     * `audio-playback`: the value "is remembered for that publication and offered as the
     * default for others in the same series". Written as it is chosen rather than when the
     * book ends, because a listener who adjusts the speed and then loses the process would
     * otherwise be asked the same question again.
     */
    fun setSpeed(speed: PlaybackSpeed) {
        PlaybackHost.setSpeed(speed)
        val publication = _following.value ?: return
        preferences?.rememberSpeed(publication.id, publication.series, speed.rate)
    }

    /**
     * The picture the player drew, handed to the system's own controls.
     *
     * `audio-playback`: the lock screen and the shade are "given that same artwork rather than
     * a second one". Written under the cache directory and handed over as a file, because
     * media3 loads a session's artwork from a URI — a `file://` one goes through the same data
     * source that plays the book — and a bitmap across the binder is a copy of every pixel on
     * every refresh. The cache directory rather than files, because it is a picture the player
     * can draw again.
     *
     * Only for the publication still being followed, checked before the write and again after
     * it: a listener who started a second book while the first's picture was still being
     * written must not get the first's cover on the second's lock screen.
     */
    fun artwork(context: Context, publicationId: String, picture: Bitmap) {
        if (_following.value?.id != publicationId) return
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    val directory = File(context.cacheDir, ARTWORK_DIR).apply { mkdirs() }
                    val name = publicationId.hashCode().toUInt().toString(36)
                    File(directory, "$name.png").also { file ->
                        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    }
                }.getOrNull()
            } ?: return@launch
            if (_following.value?.id != publicationId) return@launch
            PlaybackHost.setArtwork(publicationId, Uri.fromFile(file))
        }
    }

    /**
     * Points the host's writer at this publication, and starts the tick.
     *
     * The hook is process-wide and takes a publication *id*, because `:core:playback` has
     * no business knowing what a `PublicationIdentity` is. Resolving the id back to one is
     * the app's job, and it is done by remembering the publication that was started rather
     * than by picking the id apart — a stable id is a key, not a serialisation.
     */
    internal fun follow(publication: Publication, store: ProgressStore) {
        _following.value = publication
        _lastPlayed.value = publication
        _damagedEnd.value = null
        this.store = store
        started[publication.id] = publication
        PlaybackHost.recordPosition = { id, position, parts, endedOnFailure ->
            // A book started before this process was, resumed by the notification-shade
            // carousel, reaches here with an id nothing in the app has seen. Writing the
            // position against the wrong publication is worse than not writing it, so it
            // is dropped — and that is the honest state of resumption after process death.
            //
            // **Looked up by id, not compared with [following].** [play] points [following]
            // at the new book before the host starts it, and the host writes the outgoing
            // book's position while it starts the new one. A guard on [following] dropped
            // that write, so a book another source displaced began again from the start.
            val known = started[id]
            if (known != null) {
                if (endedOnFailure && _following.value?.id == id) _damagedEnd.value = DamagedEnd(known)
                scope.launch { write(store, known, position, parts, endedOnFailure) }
            }
        }

        watcher?.cancel()
        watcher = scope.launch {
            // The host publishes null between `play` and the first sound as well as after the
            // last one, so a null before this book has been seen playing is the gap and not
            // the ending. Seen once, the next null — or another book's id — is the session
            // let go, whichever of the three endings let it go: `PlaybackCentre` routes all of
            // them through one teardown.
            var seen = false
            PlaybackHost.nowPlaying.collect { playing ->
                when {
                    playing?.publicationId == publication.id -> seen = true
                    seen && _following.value === publication -> _following.value = null
                }
            }
        }

        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                delay(TICK_MILLIS)
                // `isPlaying` and nothing else. A paused book has already been written by the
                // pause itself, so ticking over it would rewrite the same row for ever.
                if (PlaybackHost.nowPlaying.value?.isPlaying != true) continue
                PlaybackHost.recordReached()
                // And the surfaces are told, on the beat the writer already runs on.
                // `audio-playback` asks the chapter in progress to state "how much of
                // itself is left"; that number is `NowPlaying.leftInPartMillis`, and a
                // playing file publishes nothing by itself — see `PlaybackCentre.refresh`.
                PlaybackHost.refresh()
            }
        }
    }

    /**
     * Starts writing reading-progress for a book already playing, which [play] never
     * started.
     *
     * [PlaybackHost.attachCarStart] lets a car choose a book directly, through
     * [app.storyarc.core.playback.PlaybackService]'s own `onSetMediaItems` rather than
     * through here — so nothing pointed [recordPosition]'s writer at it, and its guard
     * dropped every position the car's session reached, the same way it drops one for a
     * book the system resumed after this process died. [watchCarStarts] is what tells the
     * two apart: a resumed book's id matches nothing in the library this process has
     * loaded; a car's choice is one of the publications already in it.
     */
    private fun adopt(publication: Publication, store: ProgressStore) {
        if (_following.value?.id == publication.id) return
        follow(publication, store)
    }

    /**
     * Watches for a book playing that nothing here started, and starts writing its
     * position once the library can say which publication it is.
     *
     * Every other way a book starts calls [play] first, which points the writer at the
     * publication before the audio does — so by the time [PlaybackHost.nowPlaying] reports
     * it, [following] already agrees and this does nothing. Only a car's direct choice
     * reaches [PlaybackHost.nowPlaying] first. Runs for the life of the process, from
     * [CarShelf.follow]'s own effect, so it shares that scope rather than opening a second
     * one — see `AppShell`.
     */
    suspend fun watchCarStarts(publications: StateFlow<List<Publication>>, store: ProgressStore) {
        PlaybackHost.nowPlaying.collect { playing ->
            carStartedBook(_following.value?.id, playing?.publicationId, publications.value)
                ?.let { adopt(it, store) }
        }
    }

    /**
     * The listener's decision that a book which ended on a failed part counts as finished.
     *
     * Through the same mark the library's own "Mark as read" uses, so the position the failure
     * left is kept and only the finished flag is set. Once: a second call writes nothing.
     */
    fun markDamagedEndFinished() {
        val end = _damagedEnd.value?.takeIf { !it.marked } ?: return
        val store = store ?: return
        _damagedEnd.value = end.copy(marked = true)
        scope.launch { store.mark(end.publication.identity, isFinished = true) }
    }

    private suspend fun write(
        store: ProgressStore,
        publication: Publication,
        position: PlaybackPosition,
        parts: List<PlaybackPart>,
        endedOnFailure: Boolean,
    ) {
        val record = ReadingProgress(
            identity = publication.identity,
            position = ListenedPosition.of(position, parts),
            // `reading-progress`: finishing by listening is marked by the same rule
            // that marks a comic finished on its last page. Finished is sticky in the
            // store, so a listener who plays on past the end does not unmark it.
            isFinished = ListenedPosition.isFinished(position, parts, endedOnFailure),
            updatedAtEpochMillis = System.currentTimeMillis(),
        )
        store.save(record)
        afterSave?.invoke(publication.id, record)
    }
}

/** A book that ended on a failed part, and whether the listener has marked it finished. */
internal data class DamagedEnd(val publication: Publication, val marked: Boolean = false)

/**
 * Which publication [PlayingBook.watchCarStarts] should adopt, or null when there is
 * nothing new to.
 *
 * Lifted beside the object rather than inside it so a test can drive the rule with a list
 * of its own choosing, the same reason `ServerShelfTiles` and `LibraryAway.everythingAway`
 * are free functions: [PlayingBook]'s own state is a singleton wired to a real
 * [PlaybackHost] and a real clock, which a test cannot reach without one of each.
 *
 * Null whenever nothing is playing, or whenever the id playing is already the one being
 * followed -- the ordinary case, where [PlayingBook.play] pointed the writer at it before
 * the audio did. Null too when the id matches nothing in [publications]: a book the system
 * resumed after this process died is exactly as unresolvable as one a car chose, and this
 * is the one case where that honestly is the right answer -- the library has nothing to
 * adopt it as.
 */
internal fun carStartedBook(
    followingId: String?,
    playingId: String?,
    publications: List<Publication>,
): Publication? {
    if (playingId == null || playingId == followingId) return null
    // An audiobook, and nothing else. A car can only ever have started one, and the one
    // other way a session arrives here unannounced is the read-aloud voice, which is a
    // `PlayerSource` over an EPUB since task 13.2. Adopting that would point
    // `reading-progress`' writer at a reflowable book and write a listening position over
    // its locator -- the voice writes its own, sentence by sentence, in `ReadAloudHost`.
    return publications.firstOrNull { it.id == playingId && it.format.isAudio }
}
