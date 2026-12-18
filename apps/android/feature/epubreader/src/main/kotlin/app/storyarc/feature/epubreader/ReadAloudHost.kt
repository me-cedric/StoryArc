package app.storyarc.feature.epubreader

import android.app.PendingIntent
import android.app.TaskStackBuilder
import android.content.Context
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.TotalProgression
import app.storyarc.core.persistence.ProgressStore
import app.storyarc.core.playback.PlaybackHost
import app.storyarc.core.playback.PlaybackPart
import app.storyarc.core.playback.PlaybackSession
import app.storyarc.core.playback.SpokenAudio
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

/**
 * The screen drawing the sentence being spoken, while one is on screen.
 *
 * Everything on this interface needs a navigator, which is exactly why none of it belongs
 * to the session: a listener who closes the book still hears the voice, and there is simply
 * nothing to draw until they open it again.
 */
internal interface SpokenSentenceFollower {
    /** Draws the sentence and brings the page to it. */
    suspend fun drawSpokenSentence(sentence: Sentence)

    /** Takes the spoken highlight off the page when the voice stops. */
    suspend fun withdrawSpokenHighlight()
}

/**
 * The engine and its cursor, as the host drives them.
 *
 * What [ReadAloudController] is, without the `TextToSpeech` behind it. The host's rules —
 * when a session is announced, when it is torn down, and in what order a voice is started and
 * watched — are asserted against a voice a test can build in one line, because the real one
 * needs a Readium `Publication` and a speech engine before it says a word. Nothing here is
 * wider than what [ReadAloudHost] already called.
 */
internal interface SpokenVoice {
    /** The application context the session hands to the player's media service. */
    val context: Context

    /** Whether the voice is running, and what silenced it if it is not. */
    val session: StateFlow<PlaybackSession>

    fun start(from: Locator?)
    fun toggle()
    fun skip(forward: Boolean)
    fun stop()
    fun release()

    /**
     * How fast the voice speaks, as the rate the player states.
     *
     * `audio-playback` asks for speed on the player whatever is speaking, and 1.0 is the
     * ordinary pace for both engines — `TextToSpeech.setSpeechRate` takes the same
     * multiplier `media3` takes, so neither end needs a mapping.
     */
    fun setSpeed(rate: Double)

    /** Moves the walk to the start of a reading-order resource. See [SpokenSentences.restart]. */
    fun jumpTo(resourceIndex: Int)

    /** Finishes the sentence being said, then goes quiet. The sleep timer's ending. */
    fun stopAtSentenceEnd()

    /** The sleep timer's fade, 0…1, for the next sentence. See [SpokenVolume]. */
    fun setVolume(gain: Float)
}

/**
 * The voice, which outlives the screen that started it.
 *
 * `ebook-reader`: "the session SHALL outlive the screen it was started from", and closing
 * the publication returns the listener to what they were doing "rather than being kept in
 * the book". Android was most of the way there already — the voice has always run in a
 * `mediaPlayback` foreground service, so it survives the app being backgrounded — but the
 * [ReadAloudController] that drives it belonged to `EpubReaderActivity`, and `onDestroy`
 * released it. Finishing the reader while the app stayed in the foreground stopped the
 * voice, which is a different case from backgrounding and the one nothing answered.
 *
 * **Where this lives, and why here.** An `object`, because a process-wide singleton is the
 * only lifetime longer than every activity, and because `ebook-reader` allows exactly one
 * session: "two books cannot be read aloud at once". It lives in this module rather than a
 * new one because it holds a Readium `Publication`, and ADR-0005 keeps Readium behind this
 * module — a feature module may not depend on another, and the app module already depends
 * on this one to open the reader.
 *
 * **What it owns and what it does not.** It owns the controller, the book being spoken, and
 * where the position is written. The notification, the lock screen and the car row are the
 * player's media session, through `PlaybackHost.startVoice` (task 13.2). It does not own
 * the highlight or the page: those need a navigator, so an activity that happens to be on
 * screen registers as a [SpokenSentenceFollower] and is let go without a word when it goes.
 *
 * **One session in the app, not one per engine.** `audio-playback` allows exactly one thing
 * to speak — "two books speaking at once is never what was meant" — and until this object
 * was a [SpokenAudio.Speaker] that rule was enforced one engine at a time: this host knew
 * about voices and `PlaybackHost` knew about narrated files, and neither knew about the
 * other, so a narrated audiobook and a spoken EPUB could speak together. [begin] now silences
 * everything through the one authority, and `EpubReaderActivity` asks that authority rather
 * than asking this object about itself.
 *
 * iOS's `ReadAloudCentre` is the same object with the same three jobs, and needs no such
 * arbiter: its voice is already a second `PlaybackSource` inside the one `PlayerCentre`.
 */
internal object ReadAloudHost : SpokenAudio.Speaker {

    /**
     * The scope the session's own work runs in.
     *
     * Not an activity's `lifecycleScope`, which is the whole ownership change: work
     * scheduled on a dying activity's scope is cancelled with it, and the voice is not.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _session = MutableStateFlow(PlaybackSession())

    /** Whether the voice is running, and what silenced it if it is not. */
    val session: StateFlow<PlaybackSession> = _session.asStateFlow()

    private val _book = MutableStateFlow<SpokenBook?>(null)

    /**
     * The book being spoken, or null when nothing is.
     *
     * What the notification says, and where its way back goes. Null is also the answer to
     * "is there a transport at all".
     */
    val book: StateFlow<SpokenBook?> = _book.asStateFlow()

    /**
     * The publication being spoken — its id and title — or null. This host's half of what
     * [SpokenAudio] answers for both engines; the title is what a displacement notice names.
     */
    override val speaking: SpokenAudio.Spoken?
        get() = _book.value?.let { SpokenAudio.Spoken(it.id, it.title) }

    /**
     * A synthesised voice: the one kind whose displacement owes the listener a word. See
     * [VoiceStoppedNotice] for why a narrator's does not.
     */
    override val kind: SpokenAudio.Kind = SpokenAudio.Kind.VOICE

    /**
     * Ends the voice because something else is about to speak.
     *
     * [end] rather than a teardown of its own: a session displaced by a narrated book and a
     * session the listener stopped are the same ending, and the position needs no writing
     * here because [sentenceSpoken] has already written every sentence as it was said.
     */
    override fun endSpeaking() = end()

    init {
        // From the initialiser, which runs on the first access to this object — and starting
        // to speak *is* an access, so a host that has not registered has never spoken.
        SpokenAudio.shared.register(this)
    }

    private var controller: SpokenVoice? = null
    private var position: SpokenPosition? = null
    private var watching: Job? = null

    /**
     * The voice as the shared player sees it, while a session is running.
     *
     * Held here rather than inside the controller because it is the *session's* half: it
     * outlives every screen exactly as the rest of this object does, and it is what
     * [finish] has to take off the player when the voice goes quiet.
     */
    private var source: ReadAloudSource? = null

    /**
     * The screen drawing the sentence, while one is on screen.
     *
     * Weak, and that is the whole of the ownership change: the session refers to the
     * screen, never the other way round, so an activity going away cannot take the voice
     * with it.
     */
    private var follower: WeakReference<SpokenSentenceFollower>? = null

    /** The sentence being spoken, kept so a reader that opens the book can draw it. */
    private var spoken: Sentence? = null

    // MARK: starting, and changing hands

    /**
     * Takes a session over from the reader that started it.
     *
     * Everything the session needs afterwards is passed in here, because after this call
     * the activity is free to be destroyed: the publication to walk, where to write the
     * position, and what to say about the book. The follower is the one thing allowed to go.
     *
     * **It silences the app rather than itself.** This used to call [end], which reaches only
     * the voice — so pressing *read aloud* while an audiobook was being narrated left two
     * things speaking. [SpokenAudio.silence] reaches both, and each writes where it reached
     * before it stops, which is what `audio-playback` asks for by name. iOS's
     * `PlayerCentre.begin` ends the outgoing session the same way and for the same reason.
     */
    fun begin(
        context: Context,
        book: SpokenBook,
        publication: Publication,
        position: SpokenPosition,
        from: Locator?,
        drawnBy: SpokenSentenceFollower,
    ) = begin(
        book = book,
        position = position,
        from = from,
        drawnBy = drawnBy,
        // The player's chapter list for a voice, read off the publication once. See
        // [SpokenParts]: the reading order is the list and the contents are what name it.
        parts = SpokenParts.of(position.readingOrder, SpokenParts.titles(publication.tableOfContents)),
    ) { onSentence ->
        ReadAloudController(
            context = context.applicationContext,
            publication = publication,
            onSentence = onSentence,
        )
    }

    /**
     * The same session, narrated from the publication's media overlay instead of spoken.
     *
     * `ebook-reader`, *Narration from media overlays*: one host, one source, one notification.
     * Only the voice differs, so everything above this call is the synthetic voice's own.
     */
    fun beginNarration(
        context: Context,
        book: SpokenBook,
        publication: Publication,
        narration: Narration,
        position: SpokenPosition,
        from: Locator?,
        drawnBy: SpokenSentenceFollower,
    ) = begin(
        book = book,
        position = position,
        from = from,
        drawnBy = drawnBy,
        parts = SpokenParts.of(position.readingOrder, SpokenParts.titles(publication.tableOfContents)),
    ) { onSentence ->
        NarrationController(
            context = context.applicationContext,
            publication = publication,
            track = narration.track,
            audioFor = narration.audioFor,
            discard = narration.discard,
            onSentence = onSentence,
        )
    }

    /**
     * The same, over whatever [voice] builds — which is how `ReadAloudHostTest` reaches the
     * rules below without a speech engine.
     *
     * **The voice is started before it is watched, and the order is the fix.** [SpokenVoice.session]
     * is a `StateFlow`, and a collector launched on `Dispatchers.Main.immediate` receives the
     * current value synchronously, inside `launch`. Watched first, a controller that has not
     * started yet hands the watcher the idle session it was born with, the watcher reads idle as
     * *the session ended*, and [finish] tears the voice down — cancelling its scope, abandoning
     * audio focus it has not yet asked for, and clearing [book] — all before [SpokenVoice.start]
     * has run. `start` then asks for focus, binds the engine, and posts its first sentence onto a
     * cancelled scope, so the engine connects and never says a word. Every Android frame of a
     * displaced voice taken between 2026-09-05 and 06 shows exactly that, and `logcat` shows the
     * abandon two milliseconds *before* the request. Started first, the first value the watcher
     * sees is the started session — or an idle one for a voice that could not start, which is
     * the one case where tearing down straight away is right.
     */
    internal fun begin(
        book: SpokenBook,
        position: SpokenPosition,
        from: Locator?,
        drawnBy: SpokenSentenceFollower,
        parts: List<PlaybackPart> = emptyList(),
        voice: (onSentence: suspend (Sentence) -> Unit) -> SpokenVoice,
    ) {
        // Named, so restarting the book already being spoken is a restart and not a
        // displacement that would tell the listener their voice stopped while it speaks on.
        SpokenAudio.shared.silence(toSpeak = book.id)
        val speaking = voice(::sentenceSpoken)
        controller = speaking
        this.position = position
        this.follower = WeakReference(drawnBy)
        _book.value = book
        speaking.start(from)
        // The one session, drawn by the one player. `audio-playback`: "every source of
        // spoken audio — a narrated audiobook and the read-aloud voice alike — SHALL drive
        // that one surface". Built after the voice has started, because an idle source is
        // one `PlaybackCentre` lets go of in the same breath — see [PlaybackHost.startVoice].
        val listed = parts
            .ifEmpty { position.readingOrder.map { PlaybackPart(title = "") } }
            .ifEmpty { listOf(PlaybackPart(title = "")) }
        val playing = ReadAloudSource(
            voice = speaking,
            book = book,
            parts = listed,
            readingOrder = position.readingOrder,
            openingAt = from
                ?.let { TotalProgression.indexOf(it.href.toString(), position.readingOrder) }
                ?.coerceAtLeast(0)
                ?: 0,
        )
        source = playing
        // Task 13.2: the shade, the lock screen and a car reach the voice through the player's
        // one media session. There is no second service and no second notification.
        if (speaking.session.value.isActive) {
            PlaybackHost.startVoice(speaking.context, playing, reopen = book.wayBack(speaking.context))
        }
        watching = scope.launch {
            speaking.session.collect { next ->
                // A session that has already been finished has nothing left to say. Without
                // this an ending emission could arrive after the next session had started —
                // a `StateFlow` collector resumes on its dispatcher rather than inside the
                // write — and tear down the book that had just replaced it.
                if (controller !== speaking) return@collect
                _session.value = next
                // The player draws a session's state, and a pause is a state change no
                // sentence reports. The source carries no copy of it: it reads the voice,
                // and this is what tells the surface to read the source again.
                playing.refresh()
                if (!next.isActive) finish(speaking)
            }
        }
    }

    /** A reader has opened the book being spoken, and will draw its sentence. */
    fun adopt(drawnBy: SpokenSentenceFollower) {
        if (controller == null) return
        follower = WeakReference(drawnBy)
    }

    /**
     * The screen drawing the sentence has gone.
     *
     * The session is not touched. That is the change: `onDestroy` used to release the
     * controller, and now it only says that nobody is drawing. The highlight goes with the
     * navigator that held it, and comes back when a reader adopts the session again.
     */
    fun release(drawnBy: SpokenSentenceFollower) {
        if (follower?.get() !== drawnBy) return
        follower = null
    }

    /**
     * Draws the sentence again for a reader that has just adopted the session.
     *
     * `ebook-reader`: "reopening the publication resumes at the sentence being spoken,
     * without the voice stopping or repeating".
     */
    suspend fun redrawSpokenSentence() {
        val sentence = spoken ?: return
        follower?.get()?.drawSpokenSentence(sentence)
    }

    // MARK: the transport

    /** Pause and play, from wherever the listener reached for it. */
    fun toggle() {
        controller?.toggle()
    }

    /** The next sentence, and the one before. */
    fun skip(forward: Boolean) {
        controller?.skip(forward)
    }

    /** Ends the session: the listener closed it, or the book ran out of words. */
    fun end() {
        val ending = controller ?: return
        ending.stop()
        // Torn down here rather than left to the flow, because the caller may be about to
        // start the next session and the teardown has to have happened by then.
        finish(ending)
    }

    /**
     * The one way a session stops.
     *
     * Reached whoever ended it — the listener's stop, the end of the publication, or the
     * audio being taken for good all arrive here as the same idle session. The position is
     * not written here because it has already been written: see [sentenceSpoken].
     */
    private fun finish(ending: SpokenVoice) {
        if (controller !== ending) return
        controller = null
        // Before the player is told, so the stop it sends back down finds this session
        // already given up and returns rather than coming round again.
        source?.let { PlaybackHost.stopVoice(it) }
        source = null
        position = null
        spoken = null
        val drawing = follower?.get()
        follower = null
        watching?.cancel()
        watching = null
        ending.release()
        _book.value = null
        _session.value = PlaybackSession()
        scope.launch { drawing?.withdrawSpokenHighlight() }
    }

    // MARK: what the voice is on

    private suspend fun sentenceSpoken(sentence: Sentence) {
        spoken = sentence
        val was = _book.value
        _book.value = was?.copy(chapter = sentence.locator.title ?: was.chapter)
        // The player's chapter mark, and the shade's second line, moved. A voice crosses into
        // the next chapter by saying a sentence in it and reports nothing else, so this is
        // the only crossing there is.
        source?.reached(sentence.locator.href.toString(), _book.value?.label)
        recordReached(sentence)
        follower?.get()?.drawSpokenSentence(sentence)
    }

    /**
     * Writes down where the voice got to.
     *
     * On every sentence, not only when the session ends. A process the system reclaims gets
     * no ending at all, and the only position that survives one is a position already
     * written. While a reader is on screen its navigator writes at this same rate, because
     * the page follows the voice; this is that rate carrying on after the screen has gone.
     */
    private fun recordReached(sentence: Sentence) {
        val writer = position ?: return
        val reached = writer.reached(sentence.locator)
        if (!reached.isRecordable) return
        scope.launch { writer.record(reached) }
    }

}

/**
 * Back to the book, at the sentence being spoken: where a tap on the shade's notification goes.
 *
 * `ebook-reader`: choosing the transport opens "the publication … at the sentence being
 * spoken, without the voice stopping". The session writes the position it reaches on every
 * sentence, so the reader opens at the recorded position, and that position is the sentence
 * the voice is on. A reader rebuilt this way adopts the running session rather than starting a
 * second one.
 *
 * The launcher's entry point stays underneath as the parent of the back stack: a listener who
 * lands in the book from the shade and presses back expects their library.
 */
internal fun SpokenBook.wayBack(context: Context): PendingIntent? {
    val stack = TaskStackBuilder.create(context)
    context.packageManager.getLaunchIntentForPackage(context.packageName)?.let(stack::addNextIntent)
    stack.addNextIntent(EpubReaderActivity.intent(context, location, title, series))
    return stack.getPendingIntent(0, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

/**
 * Where a session's position goes, with no screen involved.
 *
 * Everything the writer needs is copied out of the reader when the session begins, so the
 * write does not depend on an activity, a navigator or a view model that may be long gone
 * by the time the voice reaches the sentence being recorded.
 *
 * iOS pins the same type in `ReadAloudCentre.swift`.
 */
internal data class SpokenPosition(
    val identity: PublicationIdentity,
    /** The reading order's hrefs, which is what turns a locator into a percentage. */
    val readingOrder: List<String>,
    val store: ProgressStore?,
) {

    /** Turns Readium's locator into the position `reading-progress` records. */
    fun reached(locator: Locator): ReachedPosition = ReachedPosition(
        locator = locator.toJSON().toString(),
        // The rule lives in `:core:model` so both platforms answer it the same way, and
        // because it is subtler than it looks: in scroll mode Readium reports `0.0` rather
        // than nothing.
        progression = TotalProgression.resolve(
            reported = locator.locations.totalProgression,
            within = locator.locations.progression ?: 0.0,
            resourceIndex = TotalProgression.indexOf(locator.href.toString(), readingOrder),
            resourceCount = readingOrder.size,
        ),
    )

    suspend fun record(reached: ReachedPosition) {
        store?.save(reached.record(identity, System.currentTimeMillis()))
    }
}
