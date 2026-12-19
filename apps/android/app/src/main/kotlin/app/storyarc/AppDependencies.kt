package app.storyarc

import android.annotation.SuppressLint
import android.content.Context
import android.os.storage.StorageManager
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.OpdsCredential
import app.storyarc.core.catalogue.OpdsOrigin
import app.storyarc.core.format.HttpSource
import app.storyarc.core.format.PublicationAccess
import app.storyarc.core.kavita.KavitaClient
import app.storyarc.core.komga.KomgaSession
import app.storyarc.core.model.Source
import app.storyarc.core.kosync.KosyncSync
import app.storyarc.core.persistence.CertificatePinStore
import app.storyarc.core.persistence.KosyncAccountStore
import app.storyarc.core.persistence.CleanupChoices
import app.storyarc.core.persistence.CredentialStore
import app.storyarc.core.persistence.DownloadStore
import app.storyarc.core.persistence.KavitaCardStore
import app.storyarc.core.persistence.KavitaProgressStore
import app.storyarc.core.persistence.KomgaProgressStore
import app.storyarc.core.persistence.LibraryPreferences
import app.storyarc.core.persistence.PlaybackPreferences
import app.storyarc.core.persistence.ProgressStore
import app.storyarc.core.persistence.ReaderPreferences
import app.storyarc.core.persistence.ScanJournal
import app.storyarc.core.persistence.SettingsStore
import app.storyarc.core.persistence.ShelvesStore
import app.storyarc.core.persistence.SourceStore
import app.storyarc.core.smb.SmbClient
import app.storyarc.core.audiobookshelf.AudiobookshelfClient
import app.storyarc.feature.library.AudiobookshelfSession
import app.storyarc.feature.library.DownloadQueue
import app.storyarc.feature.library.SmbLocator
import app.storyarc.feature.library.SmbPage
import app.storyarc.feature.library.PageStreamAddress
import app.storyarc.feature.library.SourceRangeTransport
import app.storyarc.feature.library.migratingOpdsStrays
import app.storyarc.feature.library.movingCatalogueKeys

/**
 * Every store the app opens, opened once.
 *
 * One store per kind for the whole app, which ADR-0006 requires rather than merely prefers:
 * the local record is authoritative, so the reader writing a position and the library
 * reading one have to be the same object. Two would disagree about where the reader is.
 *
 * Gathered here rather than in `onCreate` because a screen that needs six of them should
 * take one parameter, and because the composition can then be given the whole set without
 * the activity threading each one through by hand.
 *
 * The download queue lives here for the same reason a store does, which [queue] sets out: one
 * for the whole app, and it has to outlive every screen that starts a transfer.
 */
internal class AppDependencies private constructor(private val context: Context) {
    val progress: ProgressStore = ProgressStore.open(context)
    val libraryPreferences: LibraryPreferences = LibraryPreferences.open(context)
    val readerPreferences: ReaderPreferences = ReaderPreferences.open(context)
    val playbackPreferences: PlaybackPreferences = PlaybackPreferences.open(context)
    val settings: SettingsStore = SettingsStore.open(context)
    val sources: SourceStore = SourceStore.open(context)
    val shelves: ShelvesStore = ShelvesStore.open(context)
    /**
     * Null where the platform keystore refuses to open, which `sources` treats as a source
     * with no secret rather than as a failure: the library still browses, and only the
     * screens that need a secret say so.
     */
    val credentials: CredentialStore? = CredentialStore.open(context)
    val pinStore: CertificatePinStore = CertificatePinStore.open(context)

    /**
     * One pin set for the whole app, loaded once. Shared between adding a catalogue and
     * browsing one on purpose: a certificate the reader accepted while adding a server has
     * to still be accepted when its covers load.
     */
    val pins: CertificatePins = CertificatePins(pinStore.pins()).also { KavitaClient.defaultPins = it }

    /**
     * The KOReader sync account. Handed to `KosyncSync`, which the readers and the Settings rows
     * reach without a parameter, the way `KavitaClient.defaultPins` is. Null where the keystore
     * refuses to open: no key can be kept, so no server is offered.
     */
    val kosyncAccounts: KosyncAccountStore? = credentials
        ?.let { KosyncAccountStore(context.getSharedPreferences("app.storyarc.kosync", Context.MODE_PRIVATE), it) }
        ?.also { accounts ->
            KosyncSync.accountStore = accounts
            KosyncSync.accounts = { accounts.load() }
            KosyncSync.pins = pins
            KosyncSync.pinStore = pinStore
        }

    val downloads: DownloadStore = DownloadStore.open(context)
    /** D7's "Keep" action on the end screen. */
    val cleanupChoices: CleanupChoices = CleanupChoices.open(context)
    val kavitaProgress: KavitaProgressStore = KavitaProgressStore.open(context)
    val komgaProgress: KomgaProgressStore = KomgaProgressStore.open(context)

    /** Pull on open and push on close for a Komga book, whichever way it was opened. */
    val komga = KomgaSession()

    /** Which downloaded Audiobookshelf books report their position, and to which server. */
    val audiobookshelf = AudiobookshelfSession { AudiobookshelfClient(pins) }

    /**
     * What each Kavita server said about the downloads it produced. Held because removing a
     * source removes its downloads, and what was cached about them goes too.
     */
    val kavitaCards: KavitaCardStore = KavitaCardStore.open(context)

    /**
     * What an interrupted scan wrote down, so the next one picks up rather than starting
     * again. `local-library` requires a scan to be "cancellable and resumable".
     */
    val scanJournal: ScanJournal = ScanJournal.open(context)

    /**
     * The one app-level download queue, built on first use and kept for as long as the app
     * runs -- the only writer of [downloads].
     *
     * **The bug this closes.** A queue keyed per catalogue -- by the origin and the credential
     * it was given -- held its own in-memory copy of [downloads]' records. Two of them open at
     * once, or one of them beside a screen with no queue of its own writing [DownloadStore]
     * directly, each saved over whatever the other had just written: a Stop that did not reach
     * the running transfer, a Kavita keep or a source removal undone by the next catalogue's
     * queue pumping. One instance, asked for however many catalogues are open, is what removes
     * the race rather than narrowing it.
     *
     * **Multiple sources, one queue.** The queue used to capture one source's origin and
     * credential at construction, which a single app-wide instance cannot do: it runs
     * downloads for every source at once. [DownloadQueue.enqueue] and its neighbours take the
     * source explicitly instead, from the page that knows it, and [credentialFor] resolves a
     * transfer's credential from the record's own source id rather than from one source pinned
     * to the queue -- the origin itself needs no such change, because [app.storyarc.core.catalogue.OpdsClient]
     * already falls back to the address's own origin when none is fixed on it.
     *
     * A held [Lazy] rather than a `by lazy` property, so [open] -- and a test -- can ask
     * [queueIsBuilt] whether this has already run, which a delegated property does not
     * expose without reflection. dl-core 1.3 asks [open] to force it before any screen does.
     */
    private val lazyQueue = lazy {
        // dl-core 1.2: a record from before source-keyed ids is re-keyed here, because this is
        // the only queue the app builds and it has no single origin to match against.
        downloads.migratingOpdsStrays(sources.registry().sources)
        DownloadQueue(
            context,
            pins,
            downloads,
            credential = ::credentialFor,
            sourceOrigin = { id -> sources.registry()[id]?.locator?.let(OpdsOrigin::of) },
            // The reader's own choices, read from the store on every pump rather than
            // captured here. Without this the queue answers from `AppSettings.Defaults`,
            // where Wi-Fi-only is off and there is no storage limit -- so it is never
            // held, and a queue that is never held has nothing to resume.
            settings = settings::settings,
        )
    }
    val queue: DownloadQueue get() = lazyQueue.value

    /** Whether [queue] has been built. See [lazyQueue]. */
    val queueIsBuilt: Boolean get() = lazyQueue.isInitialized()

    /**
     * A transfer's credential, resolved from the record's own source rather than from a
     * single source fixed on the queue.
     *
     * **Also where this queue keeps the promise its own `origin?.admits(url)` check no
     * longer can.** `DownloadQueue`'s transfer path derives `home` from `download.remote`
     * itself whenever the queue's `origin` is null -- true for this queue always, now that
     * it runs every source at once -- so `home.admits(download.remote)` compares a value
     * against itself and is never false. Refusing here, before a credential is even looked
     * up, unless the record's *own* source really is configured at the address the record
     * is about to be fetched from, is what keeps `sources`' "data leaves the device only to
     * the sources the user configured" true for a shared queue.
     *
     * A fresh [downloads] read rather than the queue's own state: this closure is built
     * before the queue that will call it exists, so it cannot capture the queue, and asking
     * disk once per attempted transfer is the cost of a queue that is no longer one
     * catalogue's own.
     */
    private fun credentialFor(downloadId: String): OpdsCredential? {
        val source = sourceEligibleForCredential(downloadId) ?: return null
        return source.credentialReference?.let { credentials?.secret(it) }?.let(OpdsCredential::of)
    }

    /**
     * The record's own source, but only when that source is really configured at the
     * address the record names -- the gate [credentialFor] asks before it will even look up
     * a secret. Separated from it because the secret store is the platform Keystore, which
     * only a device or an emulator can open; a test asks this instead, and proves the origin
     * check without needing one.
     *
     * Internal, not private, for exactly that test.
     */
    internal fun sourceEligibleForCredential(downloadId: String): Source? {
        val download = downloads.library()[downloadId] ?: return null
        val sourceId = download.sourceId ?: return null
        val source = sources.registry().sources.firstOrNull { it.id == sourceId } ?: return null
        val sourceOrigin = source.locator?.let(OpdsOrigin::of) ?: return null
        return source.takeIf { sourceOrigin.admits(download.remote) }
    }

    /**
     * How the reader reaches a share, and an address that is still arriving.
     *
     * Registered from here because this is where the source registry and the credential
     * store both are; `core:format` stays unaware that SMB exists, which is the only way
     * that dependency can point.
     */
    private fun registerShareAccess() {
        // `offline-downloads`' *Reading while downloading*. Without this line the ranged
        // reader is built, tested and unreachable: nothing else registers `http`, so an
        // acquisition URL handed to `PublicationAccess` would be opened as a local file.
        //
        // `SourceRangeTransport` rather than the default: a streamed read has to carry the
        // same credential and trust the same certificates the download queue does, or a
        // catalogue behind Basic, Bearer or a pinned self-signed certificate answers 401 or
        // fails TLS the moment a reader opens a book while it is still arriving -- dl-core 1.6.
        HttpSource.register { SourceRangeTransport(pins, credentials) { sources.registry().sources } }
        // `opds-catalog`'s *Page streaming*: the same credential and pins, one request a page.
        PageStreamAddress.register(SourceRangeTransport(pins, credentials) { sources.registry().sources })

        // A remote PDF streams through a proxy descriptor (close-the-audited-gaps 14.15).
        context.getSystemService(StorageManager::class.java)?.let(PublicationAccess::streamPdfsThrough)

        PublicationAccess.register("smb") { path ->
            val (source, inside) = sources.registry().sources
                .firstNotNullOfOrNull { candidate ->
                    SmbPage.of(candidate, credentials)?.let { page ->
                        SmbLocator.inside(path, page.address)?.let { page to it }
                    }
                }
                // The path is deliberately not interpolated: a share path names a
                // reader's machine and their folders, and this string can reach a crash
                // report. Carried over from the call site this moved out of.
                ?: error("no share holds ${'$'}path")
            SmbClient(source.address).open(inside)
        }
    }

    companion object {
        // Holds the application context only, which lives as long as the process.
        @SuppressLint("StaticFieldLeak")
        @Volatile private var opened: AppDependencies? = null

        /**
         * Opened once per application, against its context, so nothing here outlives its own
         * owner. A recreated activity gets the same set: a second queue would reclaim the
         * first one's running row and transfer it twice (`publication-detail` 6.4).
         */
        fun open(context: Context): AppDependencies = synchronized(this) {
            val application = context.applicationContext
            opened?.takeIf { it.context === application }
                ?: AppDependencies(application).apply {
                    // Before anything reads the registry, so no row keeps a feed key in the
                    // preferences that a backup carries.
                    sources.movingCatalogueKeys(credentials)
                    registerShareAccess()
                    // dl-core 1.3: the queue used to come to life only when a reader opened a
                    // catalogue page (`AppScreens.kt`'s `remember`), so nothing restarted a
                    // queued or held download after process death until then. Read here, before
                    // any screen, to build it now instead.
                    queue
                }.also { opened = it }
        }
    }
}
