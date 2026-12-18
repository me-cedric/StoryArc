package app.storyarc.feature.library

import android.content.Context
import androidx.compose.runtime.RememberObserver
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.OpdsAcquisition
import app.storyarc.core.catalogue.OpdsClient
import app.storyarc.core.catalogue.OpdsCredential
import app.storyarc.core.catalogue.OpdsEntry
import app.storyarc.core.catalogue.OpdsError
import app.storyarc.core.catalogue.OpdsOrigin
import app.storyarc.core.format.CoverCache
import app.storyarc.core.format.IndexException
import app.storyarc.core.format.PublicationIndexer
import app.storyarc.core.model.AppSettings
import app.storyarc.core.model.Download
import app.storyarc.core.model.DownloadFailure
import app.storyarc.core.model.DownloadHold
import app.storyarc.core.model.DownloadLibrary
import app.storyarc.core.model.MeteredDownload
import app.storyarc.core.model.StorageHeadroom
import app.storyarc.core.persistence.DownloadStore
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The download queue: what is waiting, what is running, and what the reader can do to it.
 *
 * `offline-downloads`' second requirement, which asks for "per-item and global pause, resume,
 * cancel" and for "a bounded number [to] run concurrently, and the bound ... lowered on a
 * metered connection".
 *
 * Before this, a download was a blocking fetch in the foreground: tapping Download on a
 * four-hundred-megabyte comic meant waiting for it with no way to stop. Now a tap enqueues
 * and returns, and the queue does the waiting. iOS's `DownloadQueue` is the same object.
 */
class DownloadQueue(
    private val context: Context,
    pins: CertificatePins,
    // Internal, not private: `DownloadQueueScreenWrites.kt` is a screen-facing extension of
    // this class kept in its own file for the 800-line cap, and needs this and [_library] to
    // write through the same cache the transfer path does -- dl-core 1.1.
    internal val store: DownloadStore?,
    private val credential: (String) -> OpdsCredential? = { null },
    /**
     * The origin of the catalogue this queue is downloading from.
     *
     * An acquisition href is a URL the *server* chose, and this queue is the one place in
     * the app that carries a credential to one with nobody watching. Null only where there
     * is no catalogue behind the queue.
     */
    private val origin: OpdsOrigin? = null,
    /**
     * The origin of the source a record names, for a queue with no [origin] of its own.
     *
     * The app-level queue runs every catalogue at once, so the rule [origin] states has to
     * come from the record's own source. Without it, the origin is the download address
     * itself, and an `https` catalogue could send its books over cleartext.
     */
    private val sourceOrigin: (UUID) -> OpdsOrigin? = { null },
    /**
     * The source this catalogue belongs to, so an enqueued download is keyed against the
     * catalogue it came from rather than its raw entry id alone.
     *
     * `offline-downloads`' *OPDS downloads are keyed by the raw entry id* (dl-core 1.2): two
     * catalogues that number their entries the same way shared one record and one file. Null
     * only where there is no catalogue behind the queue (a host test, mostly), which keeps
     * the old, unscoped id.
     */
    val sourceId: UUID? = null,
    /**
     * What the reader has asked of the queue.
     *
     * A function rather than a value: `offline-downloads` requires a paused queue to
     * "resume automatically when [Wi-Fi] returns", so the answer has to be re-asked rather
     * than captured once at construction.
     *
     * **No default, deliberately.** It used to default to [AppSettings.Defaults], and the
     * one production caller left it out -- so the shipped queue read Wi-Fi-only as off and
     * no storage limit, was never held, and had nothing to resume. Every test supplied the
     * setting and passed. A caller that has no opinion writes one out, which is a sentence
     * a reviewer can see.
     */
    private val settings: () -> AppSettings,
    /**
     * Whether the device is on Wi-Fi, now and on every change.
     *
     * A flow rather than a poll, because `offline-downloads` requires a queue paused for
     * Wi-Fi to "resume automatically when [Wi-Fi] returns", and automatically means without
     * the reader going back to the screen. Injected so a test can drive the connection.
     */
    private val onWifi: Flow<Boolean> = NetworkCost.onWifi(context),
) : RememberObserver {
    /**
     * The id a download of this entry is recorded under.
     *
     * Namespaced by source when one is known, as Kavita already keys a chapter. Without a
     * source the raw entry id stands, which keeps a queue built with none (a host test,
     * mostly) working exactly as it did.
     *
     * @param sourceId the catalogue page's own source, when this queue is the one app-level
     *   instance handed out to every page at once. Null -- the default -- falls back to the
     *   queue's own [sourceId], which is what a queue built for a single catalogue (a host
     *   test, mostly) still carries.
     */
    fun downloadId(entryId: String, sourceId: UUID? = this@DownloadQueue.sourceId): String =
        sourceId?.let { "opds:$it:$entryId" } ?: entryId

    /**
     * The entry id [downloadId] was built from, for a screen comparing a live feed's ids
     * against what is on disk.
     *
     * A download this queue did not key -- a Kavita chapter, a local keep, a stray this
     * origin does not own -- has no such prefix and is returned unchanged, which simply
     * never matches an OPDS entry id and is exactly what the pre-1.2 behaviour was.
     */
    fun rawEntryId(downloadId: String, sourceId: UUID? = this@DownloadQueue.sourceId): String {
        val prefix = sourceId?.let { "opds:$it:" } ?: return downloadId
        return downloadId.removePrefix(prefix)
    }

    /**
     * What the store holds. Reclaimed, because nothing outside this process carries a
     * transfer on Android, so a download the store calls running is one whose process died
     * mid-flight; it goes back in the queue rather than waiting for a coroutine that no longer
     * exists. A pre-1.2 stray is re-keyed before this read -- see [migratingOpdsStrays].
     */
    internal val _library = MutableStateFlow((store?.library() ?: DownloadLibrary()).reclaiming(emptySet()))

    /** What has been downloaded and what is on its way. */
    val library: StateFlow<DownloadLibrary> = _library.asStateFlow()

    private val client = OpdsClient(pins, origin)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The transfer for each running download, so it can be cancelled. */
    private val running = mutableMapOf<String, Job>()

    /** Callers waiting for a particular download to land, because they mean to open it. */
    internal val waiting = mutableMapOf<String, MutableList<CompletableDeferred<File?>>>()

    /** The series each queued download belongs to, so the indexer can name one. */
    internal val hints = mutableMapOf<String, String?>()

    /**
     * A credential handed in at enqueue, for a source whose stored secret is not the
     * credential -- `offline-downloads` 1.9. Kavita mints a short-lived bearer token from the
     * reader's API key, and [credential] reads the secure store, which holds the key. In
     * memory only: a session token written down outlives the session that minted it.
     */
    internal val given = mutableMapOf<String, OpdsCredential>()

    /**
     * How many transfers run at once.
     *
     * Two on an ordinary connection: enough that a slow server does not stall the whole
     * queue, few enough that a reader's bandwidth is not divided six ways. One on a metered
     * connection, which is what `offline-downloads` means by lowering the bound -- Data Saver
     * and a metered hotspot both land here.
     */
    private val concurrency: Int get() = if (NetworkCost.isCareful(context)) 1 else 2

    /**
     * The publications the reader has agreed to spend mobile data on.
     *
     * In memory only, and deliberately: `offline-downloads` grants the override for one
     * item, at one moment, on one connection. A grant that outlived the process would be a
     * standing permission the reader never gave.
     */
    private val overridden = mutableSetOf<String>()

    /**
     * Whether the reader has to be asked before this one is queued.
     *
     * `offline-downloads`' *Overriding once*. The answer is [MeteredDownload]'s; what this
     * adds is the two facts it needs -- whether the link is one to be careful with, and
     * whether this publication already carries a grant.
     *
     * @param sourceId the catalogue page's own source, as for [downloadId]. The app-level
     *   queue has none of its own, so without it a grant recorded under the source-keyed id
     *   is never found.
     */
    fun needsMeteredConfirmation(
        entry: OpdsEntry,
        sourceId: UUID? = this@DownloadQueue.sourceId,
    ): Boolean = MeteredDownload.needsConfirmation(
        isMetered = NetworkCost.isCareful(context),
        isOverridden = downloadId(entry.id, sourceId) in overridden,
    )

    /**
     * What the confirmation can state about the size, or null when nothing can.
     *
     * `offline-downloads` asks the confirmation to state the size, and states elsewhere that
     * a size is shown only when the server gave one -- "a fabricated one is worse than an
     * honest blank". An OPDS acquisition link carries no length, so the honest answer before
     * a first download is usually nothing, and the dialog says so in words rather than
     * showing a number nobody supplied.
     */
    fun statedBytes(entry: OpdsEntry, sourceId: UUID? = this@DownloadQueue.sourceId): Long? =
        _library.value[downloadId(entry.id, sourceId)]?.expectedBytes

    /** Whether this one may start over the connection the device is on. */
    private fun mayStart(download: Download): Boolean = MeteredDownload.mayStart(
        wifiOnly = settings().downloadOverWifiOnly,
        isMetered = !isOnWifi,
        isOverridden = download.id in overridden,
    )

    /**
     * Adds a download and starts it when there is room.
     *
     * @param overridingMeteredConnection the reader was asked whether to spend mobile data
     *   on this one, and said yes. `offline-downloads` grants that "for that item only",
     *   which is why it is recorded against the id rather than flipping a setting -- see
     *   [MeteredDownload].
     * @param sourceId which source the acquisition link came from.
     *
     *   Null where nothing states one, which keeps every existing caller valid. It is worth
     *   stating, because [LibraryViewModel.adoptDownloads] reads it off the finished record
     *   and hands it to the library row: a download enqueued without one folds onto a row
     *   that then knows nothing about where its bytes came from. `sources` also removes "the
     *   source, its cached metadata, its stored credentials, and its downloads" together,
     *   through [DownloadLibrary.removingAll], and that asks the same field.
     */
    fun enqueue(
        entry: OpdsEntry,
        acquisition: OpdsAcquisition,
        overridingMeteredConnection: Boolean = false,
        sourceId: UUID? = this@DownloadQueue.sourceId,
    ) {
        val id = downloadId(entry.id, sourceId)
        if (overridingMeteredConnection) overridden += id
        _library.value = _library.value.queueing(
            Download(
                id = id,
                sourceId = sourceId,
                title = entry.title,
                remote = acquisition.href,
                mediaType = acquisition.mediaType,
                expectedBytes = acquisition.length,
            ),
        )
        hints[id] = entry.series
        store?.save(_library.value)
        pump()
    }

    /**
     * Enqueues, then waits for the file -- for a reader who tapped to read it now.
     *
     * A reader who pressed *Read* on a metered link has explicitly asked for this one
     * publication, which is exactly the override `offline-downloads` describes -- so the
     * confirmation is the caller's to have already presented, and the grant travels with the
     * call rather than being asked for twice.
     */
    suspend fun fetch(
        entry: OpdsEntry,
        acquisition: OpdsAcquisition,
        overridingMeteredConnection: Boolean = false,
        sourceId: UUID? = this@DownloadQueue.sourceId,
    ): File? {
        downloaded(entry, sourceId)?.let { return it }
        val id = downloadId(entry.id, sourceId)
        val waiter = CompletableDeferred<File?>()
        waiting.getOrPut(id) { mutableListOf() }.add(waiter)
        val existing = _library.value[id]?.state
        val stuck = existing is Download.State.Failed ||
            existing == Download.State.Paused(Download.Pause.BY_READER)
        if (stuck) {
            // `enqueue` is a no-op once a publication is already known, and neither state
            // resolves itself: a failed download has no attempts left, and a download the
            // reader paused stays paused until asked. A reader pressing Read on either is
            // that ask -- without this, [waiter] awaits a transfer nothing is ever going to
            // start.
            if (overridingMeteredConnection) overridden += id
            hints[id] = entry.series
            resume(id)
        } else {
            enqueue(entry, acquisition, overridingMeteredConnection, sourceId)
        }
        // `offline-downloads`' *Reading while downloading*. The reader is waiting on this
        // one, so it goes to the head of the queue rather than behind whatever they lined up
        // earlier and are not reading -- on a metered link, where the bound is one, that was
        // the difference between a five-megabyte comic and a four-hundred-megabyte wait.
        promote(id)
        return waiter.await()
    }

    /**
     * Puts a download at the head of the queue.
     *
     * The order is the reader's -- `offline-downloads` gives them pause, resume, cancel and
     * reorder -- and this is that reorder asked for by opening a book. The rule about what
     * "head" means among running and finished downloads is [DownloadLibrary.promoting]'s, and
     * is asserted rather than living here.
     */
    fun promote(id: String) {
        val ahead = _library.value.promoting(id)
        if (ahead == _library.value) return
        _library.value = ahead
        store?.save(ahead)
        pump()
    }

    /** Stops a download and forgets it, deleting whatever arrived. */
    fun cancel(id: String) {
        running.remove(id)?.cancel()
        follow()
        remove(id)
        finish(id, null)
        pump()
    }

    /** Holds a download where it is. The reader asked, so the reason says so. */
    fun pause(id: String) {
        running.remove(id)?.cancel()
        follow()
        _library.value = _library.value.marking(id, Download.State.Paused(Download.Pause.BY_READER))
        store?.save(_library.value)
        finish(id, null)
        pump()
    }

    /** Puts a paused or failed download back in the queue. */
    fun resume(id: String) {
        if (_library.value[id] == null) return
        _library.value = _library.value.marking(id, Download.State.Queued)
        store?.save(_library.value)
        pump()
    }

    /** Moves a download in the queue, which is the order it will be worked through. */
    fun move(id: String, destination: Int) {
        _library.value = _library.value.moving(id, destination)
        store?.save(_library.value)
    }

    /**
     * Where a publication already downloaded lives, if it does.
     *
     * Asked of the filesystem: a download the system reclaimed is one the reader should be
     * offered again rather than shown a missing file.
     */
    fun downloaded(entry: OpdsEntry, sourceId: UUID? = this@DownloadQueue.sourceId): File? =
        fileOf(downloadId(entry.id, sourceId))

    /**
     * Forgets a download and deletes its file, then looks again because room was freed.
     *
     * Deleting a finished publication is the one remedy `offline-downloads` names for a queue
     * held by the storage limit, and a remedy that needs the reader to leave the screen and
     * come back is not one.
     */
    fun remove(id: String) {
        _library.value[id]?.let { download ->
            // The whole directory, not the one file: a stem this build did not choose is
            // still this download's bytes, and leaving them is what made the storage total lie.
            store?.remove(download)
        }
        _library.value = _library.value.removing(id)
        store?.save(_library.value)
        pump()
    }

    /**
     * Why the queue is not starting anything, if it is not.
     *
     * Null when it may run. `offline-downloads` requires a held queue to *say* what it is
     * waiting for -- "waiting for Wi-Fi", "the storage limit is reached" and "the device is
     * full" are three different situations with three different remedies, and a stalled list
     * that explains none of them is the worst of the four.
     *
     * Read from the records rather than from the connection, and that is the whole of it:
     * [pump] writes the reason onto every row it holds, so the queue's live answer and the one
     * a screen draws cannot disagree. [DownloadLibrary.hold] is the rule, asserted there, and a
     * screen that holds no queue asks it the same question.
     */
    fun held(): DownloadHold? = _library.value.hold(settings().maximumDownloadBytes)

    /**
     * Whether the volume was short of room the last time it was asked.
     *
     * Cached rather than asked on demand: [held] is read from a composable, and a filesystem
     * stat per recomposition is a cost a screen should not pay. Refreshed wherever the queue
     * is about to act -- which is the only moment the answer changes anything.
     */
    private var spaceIsLow = false

    /**
     * Whether the cover cache has already been given up for this shortage.
     *
     * `offline-downloads` evicts it "before any downloaded publication", and once is enough:
     * re-clearing an empty cache on every pump would be work that frees nothing and hides the
     * fact that the eviction did not help.
     */
    private var coversEvicted = false

    /** Asks the volume how much room is left, and remembers the answer. */
    private fun refreshHeadroom() {
        spaceIsLow = StorageHeadroom.isLow(store?.availableBytes())
    }

    /**
     * Stops the queue because the device is full, and says so on every row.
     *
     * `offline-downloads`' *Device storage is low*, all three clauses:
     *
     * - **"pauses downloads"** -- every queued and running transfer becomes
     *   [Download.Pause.OUT_OF_SPACE], which is the state and the sentence that have been in
     *   the app, translated, and unreachable since the queue was written.
     * - **"evicts the cover cache before any downloaded publication"** -- the cache goes,
     *   once. It is the only thing here the app may throw away without asking, because every
     *   byte of it can be drawn again from a file the reader still has.
     * - **"never deletes a download without asking"** -- nothing below deletes anything. The
     *   bytes already fetched stay where they are and the transfer resumes from them when
     *   there is room, which is the whole point of pausing rather than cancelling.
     */
    private fun holdForSpace() {
        running.values.forEach { it.cancel() }
        running.clear()
        follow()
        _library.value = _library.value.pausingForSpace()
        store?.save(_library.value)
        if (coversEvicted) return
        coversEvicted = true
        CoverCache(File(context.cacheDir, "covers")).clear()
    }

    /** Puts back what was only waiting for room, once there is some. */
    private fun releaseSpaceHolds() {
        coversEvicted = false
        val waiting = _library.value.resumingAfterSpace()
        if (waiting == _library.value) return
        _library.value = waiting
        store?.save(waiting)
    }

    /**
     * Holds every download the connection no longer permits, and puts back the rest.
     *
     * `offline-downloads`' *Wi-Fi only* has two halves -- downloads "pause and state that they
     * are waiting for Wi-Fi, and resume automatically when it returns" -- and the queue
     * answered only the second. [pump] started transfers and never stopped one, so a reader who
     * set the setting, began a download on Wi-Fi and walked out of range kept downloading over
     * mobile data. The setting they chose to protect their data stopped protecting it at the
     * moment a transfer was running, which is the moment it costs them money.
     *
     * The mirror of [holdForSpace] and [releaseSpaceHolds], in one call because the rule
     * decides both directions at once -- see [DownloadLibrary.reconsideringWifi]. **Nothing is
     * written when nothing changed**, which is what makes a flapping connection cheap: a report
     * that says what the last one said never reaches here at all, and one that does costs a
     * write only when a record actually moved.
     *
     * Cancelling is not deleting. The record and the bytes counted against it stay, and the
     * download is started again when Wi-Fi returns -- *from* those bytes, as of the partial
     * file [attempt] writes and the `Range` request [OpdsClient.download] asks for the rest of
     * it with. A partial the server will not carry on from starts over.
     */
    private fun holdForConnection() {
        val next = _library.value.reconsideringWifi { mayStart(it) }
        if (next == _library.value) return
        _library.value = next
        // Cancelled after the record is decided, so a transfer that ends while this runs finds
        // the row already paused. An id that is not running cancels nothing.
        next.downloads
            .filter { it.state == Download.State.Paused(Download.Pause.WAITING_FOR_WIFI) }
            .forEach { running.remove(it.id)?.cancel() }
        follow()
        store?.save(next)
    }

    /**
     * Whether the device is on Wi-Fi, as [onWifi] last reported it.
     *
     * False until the first report, which errs toward using less: the same answer the poll
     * this replaced gave while there was no network.
     */
    private var isOnWifi = false

    /**
     * Re-examines a held queue.
     *
     * Called when the network changes, and when a removal frees room. `offline-downloads`
     * promises downloads "resume automatically when [Wi-Fi] returns", and automatically means
     * without the reader going back to the screen. The same is true of room: a reader who
     * deletes a film comes back to a queue that started again by itself.
     *
     * A settings change is the third caller this was written for, and it has none yet. The
     * reader's choices do reach the queue -- `AppScreens` hands it the store, and [settings]
     * re-reads that store on every pump -- so a choice made while a catalogue page is open is
     * acted on at the next pump rather than at the moment it is made.
     */
    fun reconsider() = pump()

    /** Starts whatever should be running and is not. */
    private fun pump() {
        refreshHeadroom()
        if (spaceIsLow) {
            holdForSpace()
            return
        }
        releaseSpaceHolds()
        // Held rather than cancelled: the queue keeps its order and its progress, and
        // starts again by itself the next time this is asked.
        //
        // Waiting for Wi-Fi is decided per download -- `offline-downloads` grants the override
        // "for that item only", so one granted publication may run while the rest of the queue
        // waits -- and it is decided in both directions here, which is what stops a transfer
        // the connection no longer permits.
        holdForConnection()
        // The reader's own storage maximum stops everything, because an override is about the
        // *connection* and says nothing about the disk.
        if (_library.value.isAtLimit(settings().maximumDownloadBytes)) return
        val ready = _library.value.downloads
            .filter { it.state == Download.State.Queued && mayStart(it) }
        ready.take(maxOf(0, concurrency - running.size)).forEach { download ->
            // No catalogue entry is needed to fetch one: the record carries the address, the
            // media type and the name. An entry enqueued by a previous launch is gone from
            // `hints`, and a download that only resumes while the app that started it is
            // still alive is not the offline promise `offline-downloads` makes.
            val seriesHint = hints[download.id]
            _library.value = _library.value.marking(download.id, Download.State.Running)
            running[download.id] = scope.launch { transfer(download, seriesHint) }
        }
        follow()
    }

    /**
     * Tells the platform how much work there is, so the process survives long enough to do it.
     *
     * Called wherever [running] changes. `offline-downloads` asks for a backgrounded download
     * to continue as far as the platform allows, and on Android that is exactly as far as the
     * process lives.
     */
    private fun follow() {
        val percent = DownloadService.percent(_library.value.downloads)
        lastPercent = percent
        DownloadService.follow(context, running.size, percent)
    }

    /** What the last [follow] sent, so progress tells the platform only when the bar moves. */
    private var lastPercent = -1

    private suspend fun transfer(download: Download, seriesHint: String?) {
        while (true) {
            val file = attempt(download, seriesHint)
            if (file != null) {
                running.remove(download.id)
                follow()
                finish(download.id, file)
                pump()
                return
            }
            val current = _library.value[download.id] ?: break
            // `offline-downloads`: "a failed verification re-queues it once". The bytes
            // arrived and were not a book, so [attempt] put the download back in the queue
            // rather than failing it. Left there for the pump to start again, and -- the
            // part that matters -- nobody waiting to *read* it is told it failed, because
            // it has not.
            if (current.state == Download.State.Queued) {
                running.remove(download.id)
                follow()
                pump()
                return
            }
            val failed = current.state as? Download.State.Failed ?: break
            if (!DownloadLibrary.shouldRetry(current)) break
            delay(DownloadLibrary.backoffMillis(failed.attempts))
            _library.value = _library.value.marking(download.id, Download.State.Running)
        }
        running.remove(download.id)
        follow()
        finish(download.id, null)
        pump()
    }

    /**
     * One fetch of one download, resumed from whatever the last one left behind.
     *
     * The bytes land in the download's own partial file rather than at its finished path, so
     * an interrupted transfer leaves an offset the next attempt asks the server for --
     * `offline-downloads`' *Resuming after interruption*. The partial becomes the publication
     * only once the whole of it has arrived.
     */
    private suspend fun attempt(download: Download, seriesHint: String?): File? = try {
        val store = store ?: throw IOException("no download store")
        // Read here rather than inside the block below, and before the first suspension:
        // `DownloadQueueWakingTest` counts these calls to count started transfers, and a
        // credential read after a suspension counts a transfer that has not started yet.
        val credential = given[download.id] ?: credential(download.id)
        // The rule `OpdsClient` applies to a feed, against the record's own source: an
        // address that steps down from that source's `https` is not fetched at all.
        val home = origin ?: download.sourceId?.let(sourceOrigin) ?: OpdsOrigin.of(download.remote)
        if (home?.downgrades(download.remote) == true) throw OpdsError.RefusedAddress
        val partial = store.partial(download)
        val file = withContext(Dispatchers.IO) {
            store.prepare(partial)
            // Both callbacks run on this IO thread while the main thread writes the same
            // flow, so they go through `update`. A plain read-then-set here put back a record
            // the main thread had just cancelled, or dropped one it had just queued.
            client.download(
                download.remote,
                credential,
                partial,
                // `offline-downloads` wants a reader to see a transfer move, not every
                // packet relayed to them -- [OpdsClient] already throttles this call.
                onProgress = { written ->
                    _library.update { it.advancing(download.id, written) }
                    if (DownloadService.percent(_library.value.downloads) != lastPercent) follow()
                },
                // Told when the server answers, so the row states it while it is drawn.
                onAttempt = { attempt -> _library.update { it.recordingAttempt(download.id, attempt) } },
            )
            // Named after the transfer, not before it: see [typed].
            val landed = store.location(typed(download, partial))
            store.prepare(landed)
            Files.move(partial.toPath(), landed.toPath(), StandardCopyOption.REPLACE_EXISTING)
            landed
        }
        // Indexing *is* the verification. `offline-downloads` requires integrity to be
        // checked "before it is marked available offline", and with no checksum from the
        // server the honest check is whether the bytes are a publication this app can open.
        // A resumed file reaches this line the same way a first-attempt one does, so what
        // was appended is verified rather than assumed.
        PublicationIndexer.index(file, catalogueSeries = seriesHint)
        val written = file.length()
        _library.value = _library.value
            .advancing(download.id, written, written)
            .marking(download.id, Download.State.Finished)
        store.save(_library.value)
        file
    } catch (error: IndexException) {
        // Indexing *is* the verification, so this is where `offline-downloads`' "a failed
        // verification re-queues it once" is answered -- and the two ways it can fail get
        // different answers.
        //
        // **An unsupported format is not a failed verification.** The bytes are exactly
        // what the server holds; the app simply has no decoder for them. Fetching them
        // again produces the same format, so this is terminal and always was.
        //
        // **Unreadable bytes are a failed verification.** A truncated archive, a central
        // directory that is not there, a file that stops mid-entry -- the likeliest cause is
        // the transfer rather than the publication, and one more fetch is the cheapest way
        // to find out. Exactly one: a second identical result is the server's answer, and
        // asking a third time is asking a question already answered twice.
        //
        // Its own branch because `IndexException` extends `Exception` rather than
        // `IOException`: without it a truncated archive threw straight out of this
        // coroutine, and the scope it runs in has a `SupervisorJob` and no handler, so a
        // failed verification took the app down instead of marking the download failed.
        //
        // The record keeps a reason, not a sentence -- `localization` 15.9. A sentence written
        // here is in the language the app spoke on the day of the failure, and the row outlives
        // that day; [DownloadFailureWords] says it when the row is drawn.
        when (error) {
            is IndexException.Unsupported ->
                fail(download.id, DownloadFailure.UnsupportedFormat(error.format), retryable = false)
            // The four cases that replaced one `Unreadable(reason)`, answered the way that
            // one branch answered it. Which of them a re-fetch can actually help is a
            // separate question from wording a refusal, and it is not asked here.
            is IndexException.NotThere,
            is IndexException.FormatNotRecognised,
            is IndexException.ArchivePasswordProtected,
            is IndexException.ArchiveUnreadable,
            -> failVerification(download.id, DownloadFailure.Unreadable)
            // **Content protection is not a failed verification either**, and it is not an
            // unsupported format: the bytes are exactly what the server holds, the format
            // is one StoryArc reads, and this particular file is locked. Terminal, and
            // said in its own words — the unsupported message would send a reader looking
            // for a converter, and a re-fetch would download the same locked file again.
            is IndexException.ContentProtected ->
                fail(download.id, DownloadFailure.ContentProtected, retryable = false)
        }
        null
    } catch (error: OpdsError) {
        fail(download.id, CatalogueMessages.reason(error), error.isTransient)
        null
    } catch (error: IOException) {
        fail(download.id, CatalogueMessages.reaching(error))
        null
    }

    /**
     * Records that the bytes arrived and were not a publication.
     *
     * The corrupt file goes either way. On the re-queue it has to, because the next attempt
     * writes to the same path and half a comic left there is what the storage total would
     * count; on the second failure it has to for the same reason [fail] has always removed
     * it. [DownloadLibrary.failingVerification] decides which of the two this is, and that
     * rule is asserted rather than living here.
     */
    private fun failVerification(id: String, reason: DownloadFailure) {
        _library.value = _library.value.failingVerification(id, reason.stored)
        _library.value[id]?.let { download -> store?.remove(download) }
        store?.save(_library.value)
    }

    private fun fail(id: String, reason: DownloadFailure, retryable: Boolean = true) {
        _library.value = if (retryable) {
            _library.value.failing(id, reason.stored)
        } else {
            // Marked as though every attempt were spent, so the queue stops asking and the
            // reader sees the reason rather than a spinner that returns twice more.
            _library.value.marking(id, Download.State.Failed(reason.stored, DownloadLibrary.ATTEMPT_LIMIT))
        }
        _library.value[id]?.let { download ->
            // The bytes go only when nothing is going to ask for the rest of them. Network
            // loss is the first interruption `offline-downloads` names, it arrives here, and
            // deleting the partial file was what made it restart at zero: the attempt after
            // the backoff resumes from that file, so it has to outlive the failure between
            // them. A download with no attempts left, or one that failed for a reason a
            // retry cannot answer, still takes its whole directory with it.
            if (!DownloadLibrary.shouldRetry(download)) store?.remove(download)
        }
        store?.save(_library.value)
    }

    /**
     * Stops these transfers and releases whoever waits on them, and leaves the records alone.
     * For [removingAll] and [clearing], which forget the records themselves.
     */
    internal fun stop(ids: Iterable<String>) {
        ids.forEach { id ->
            running.remove(id)?.cancel()
            finish(id, null)
        }
        follow()
    }

    /** Hands the result to whoever was waiting to read it. */
    private fun finish(id: String, file: File?) {
        waiting.remove(id)?.forEach { it.complete(file) }
    }

    /** The collection of [onWifi], so it can be ended without ending the transfers. */
    private var watching: Job? = null

    /**
     * Stops watching the connection.
     *
     * A `ConnectivityManager.NetworkCallback` lives until it is unregistered, and this queue
     * is built again for every catalogue page a reader opens. Cancelling the collection makes
     * [NetworkCost.onWifi] unregister the callback.
     *
     * The transfers are left alone. `offline-downloads` asks a started download to continue
     * "as far as the platform allows", and on Android that is as far as the process lives, so
     * a reader who leaves the catalogue page keeps the bytes they were already fetching.
     */
    fun close() {
        watching?.cancel()
    }

    /**
     * Starts watching the connection, last, so every field this touches is built.
     *
     * A Kotlin initialiser block runs in declaration order, and the collection reaches [pump]
     * through [reconsider] on its very first report -- which is also what puts back a
     * transfer the process died during, the way iOS's `init` does.
     *
     * No debounce. `registerDefaultNetworkCallback` reports an interface coming up more than
     * once, and [pump] is already safe against that: it marks a record running before it
     * returns, so the next pass no longer sees it queued.
     */
    init {
        watching = scope.launch {
            onWifi.collect { wifi ->
                isOnWifi = wifi
                reconsider()
            }
        }
    }

    override fun onRemembered() = Unit

    /**
     * Compose forgets this queue with the page that remembered it, which is the queue's life.
     *
     * `AppScreens` builds it with `remember(page.url)`, so leaving the page or entering
     * another section ends it. Implementing [RememberObserver] is how that end is heard --
     * a `DisposableEffect` at the call site would be the same thing said in the caller.
     */
    override fun onForgotten() = close()

    /** Built and then never remembered, which ends it just as surely. */
    override fun onAbandoned() = close()

}
