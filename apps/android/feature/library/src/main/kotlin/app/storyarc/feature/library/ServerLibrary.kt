package app.storyarc.feature.library

import kotlin.coroutines.cancellation.CancellationException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.storyarc.core.audiobookshelf.AudiobookshelfClient
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.kavita.KavitaClient
import app.storyarc.core.komga.KomgaClient
import app.storyarc.core.smb.SmbClient
import app.storyarc.core.model.Publication
import app.storyarc.core.model.RememberedShelf
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceConnectionState
import app.storyarc.core.model.SourceKind
import app.storyarc.core.model.SourceRegistry
import app.storyarc.core.persistence.CredentialStore
import app.storyarc.core.persistence.KavitaProgressStore
import app.storyarc.core.persistence.LibraryPreferences
import app.storyarc.core.persistence.ProgressStore
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * What the configured servers put in the library, and how a row with no file is drawn.
 *
 * `library-browsing` requires one library over every source -- "publications from every
 * configured source are shown together". A folder walk cannot reach a server, so this is
 * the other half of the answer, and it lives beside the view model rather than inside it
 * because that file is already over its line cap.
 *
 * **Nothing here ever removes a row.** [ScanReconciliation] deletes only from a source
 * whose own round covered it, and a server is in no round, so a server that refuses or
 * answers nothing costs a reader nothing. `sources` asks for exactly that -- "a failed
 * refresh and an emptied source are different things" -- and it holds by construction.
 */
internal object ServerLibrary {

    /**
     * Every server's rows, with the source each came through, and which sources held back
     * more than they gave.
     *
     * @property rows every publication read, paired with its source.
     * @property partial the sources whose read stopped at its own limit rather than at the
     *   end of the source. [SourceSlice] is where that distinction is explained, and the
     *   source screen is what says it out loud.
     * @property conflicts every genuine conflict a Kavita source's own pull found during this
     *   refresh. Task 2.9: this used to be [KavitaSync.pull]'s return value, thrown away the
     *   moment it came back -- a refresh resolved the conflict (it still saves the merged
     *   record) but never told the reader one had happened, which is the one part of D3 a
     *   background refresh could not skip.
     * @property opdsNext the `next` link this read's own first page found, for every
     *   catalogue that turned out partial. 22.1: `continueReadingCatalogues` has nothing
     *   else to ask for -- a catalogue is a chain of links the server hands forward, with
     *   no page number or offset of this side's own invention.
     * @property smbQueues the folders this read's own first page of a share had not reached
     *   yet. The same reason as [opdsNext], asked of the other cursor-shaped source: a share
     *   has no page number either, only a frontier. Dropping it here made
     *   `continueReadingShares` fall back to the share's root, so a share with more folders
     *   than [SmbContributor.MAX_FOLDERS] listed its root twice and adopted the same rows
     *   again, which doubled the number the source detail screen shows a reader.
     */
    data class Reading(
        val rows: List<Pair<Publication, UUID>> = emptyList(),
        val partial: Set<UUID> = emptySet(),
        val conflicts: List<KavitaConflict> = emptyList(),
        val opdsNext: Map<UUID, String> = emptyMap(),
        val smbQueues: Map<UUID, List<String>> = emptyMap(),
        /** Sources that threw, with why. An empty slice and a failed read are not the same. */
        val failed: Map<UUID, SourceReadFailure> = emptyMap(),
        /** Sources that answered with nothing. Not a failure: the job ends quietly (design D4). */
        val empty: Set<UUID> = emptySet(),
        /** The series a Kavita source's first page could not read, for [SkippedSeries]. */
        val skipped: Map<UUID, List<Int>> = emptyMap(),
    )

    /**
     * Every server's slice, in one list, with the source each row came through.
     *
     * Per source and off the main thread, so one slow server does not hold up another or
     * the walk running beside it. A server that throws contributes nothing and costs
     * nothing.
     */
    /** A source that answered, and had nothing to give. A failure, or no answer at all, is not this. */
    internal fun answeredEmpty(read: SourceSlice?): Boolean = read != null && read.publications.isEmpty()

    suspend fun read(
        registry: MutableStateFlow<SourceRegistry>,
        credentials: CredentialStore?,
        pins: CertificatePins,
        progress: ProgressStore? = null,
        kavita: KavitaProgressStore? = null,
        preferences: LibraryPreferences? = null,
        activity: ActivityJobs? = null,
        words: (Int) -> String = { "" },
        onSlice: suspend (List<Pair<Publication, UUID>>) -> Unit = {},
    ): Reading = withContext(Dispatchers.IO) {
        val failed = mutableMapOf<UUID, SourceReadFailure>()
        val conflicts = mutableListOf<KavitaConflict>()
        val opdsCursors = mutableMapOf<UUID, String>()
        val smbFrontiers = mutableMapOf<UUID, List<String>>()
        val skipped = mutableMapOf<UUID, List<Int>>()
        val empty = mutableSetOf<UUID>()
        val slices = registry.value.sources.map { source ->
            // Each server is a job the reader can see, from the first request to the answer.
            val job = "source-read-${source.id}"
            val tracked = source.kind != SourceKind.LOCAL_FOLDER
            if (tracked) {
                activity?.start(
                    ActivityJob(
                        job, ActivityKind.SourceRead, source.displayName, words(R.string.activity_reading),
                        ActivityProgress.Indeterminate, ActivityState.Running,
                    ),
                )
            }
            val attempt = runCatching {
                slice(
                    source, credentials, pins, progress, kavita, preferences, conflicts, opdsCursors, smbFrontiers, skipped,
                ) { rows, done, total ->
                    activity?.update(job, progress = ActivityProgress.Count(done, total))
                    onSlice(rows.map { it to source.id })
                }
            }
            val thrown = attempt.exceptionOrNull()
            if (thrown is CancellationException) {
                activity?.finish(job)
                throw thrown
            }
            val read = attempt.getOrNull()
            if (thrown != null) {
                val why = SourceReadFailure.of(thrown)
                failed[source.id] = why
                activity?.fail(job, words(why.message))
            } else {
                activity?.finish(job)
            }
            // **A source that just answered is answering, and the registry says so.**
            //
            // The registry rather than a list, because this read is where the answer is
            // learned and a connection state is never persisted: every source loads as
            // *connecting* and stays there until something says otherwise, and nothing probes
            // on the path a reader takes from the shelf to a publication's page. Measured on
            // an emulator on 2026-09-11 — a catalogue this had just read nine titles from
            // still read *connecting*, so the page said *not answering right now* about a
            // server that had answered a second earlier, while *Your libraries* read
            // *Available* for that same source.
            //
            // Only what came back. A read that threw is not evidence of anything — a feed can
            // fail for a reason that is not the server — so `Unreachable` stays the probe's to
            // give, with the *since* stamp only it can carry. A local folder reads null here
            // and is not a server, so it is not marked either.
            if (read != null) {
                registry.update { it.marking(source.id, SourceConnectionState.Connected) }
            }
            if (answeredEmpty(read)) empty += source.id
            source.id to read.orEmpty()
        }
        Reading(
            rows = slices.flatMap { (id, slice) -> slice.publications.map { it to id } },
            partial = slices.filter { (_, slice) -> slice.holdsMore }.map { it.first }.toSet(),
            conflicts = conflicts,
            opdsNext = opdsCursors,
            smbQueues = smbFrontiers,
            failed = failed,
            empty = empty,
            skipped = skipped,
        )
    }

    /** What one source gives, by the kind of thing it is. */
    private suspend fun slice(
        source: Source,
        credentials: CredentialStore?,
        pins: CertificatePins,
        progress: ProgressStore?,
        kavita: KavitaProgressStore?,
        preferences: LibraryPreferences?,
        conflicts: MutableList<KavitaConflict>,
        opdsCursors: MutableMap<UUID, String>,
        smbFrontiers: MutableMap<UUID, List<String>>,
        skipped: MutableMap<UUID, List<Int>>,
        onSlice: suspend (List<Publication>, Int, Int) -> Unit,
    ): SourceSlice? =
        when (source.kind) {
            SourceKind.KAVITA_SERVER -> KavitaPage.of(source, credentials)?.address?.let { address ->
                val client = KavitaClient(address)
                val fetched = KavitaContributor.page(source.id, client, 1, kavita, onSlice)
                if (fetched.failedSeriesIds.isNotEmpty()) skipped[source.id] = fetched.failedSeriesIds
                rememberShelves(source, address, client, preferences)
                // `reading-progress`: "when a synchronising source refreshes, progress
                // recorded on other devices is merged into the local store". This refresh
                // is that moment for every Kavita source, not only the one whose browser
                // the reader happens to have open -- and it also flushes what an earlier,
                // offline session could not send. A genuine conflict is collected rather
                // than discarded, so the reader is told about it too (D3) -- task 2.9.
                if (progress != null && kavita != null) {
                    conflicts += KavitaSync.pull(fetched.chapters, kavita, progress, source.id.toString(), address)
                }
                fetched.slice
            }

            SourceKind.OPDS_CATALOG -> CataloguePage.of(source, credentials)?.let { page ->
                val fetched = OpdsContributor.page(source.id, page, pins, url = page.url)
                // Learned here, where the first page is read, so a continuation started
                // from this read's own answer has a link to ask for rather than nothing.
                fetched.next?.let { opdsCursors[source.id] = it }
                fetched.slice
            }

            SourceKind.NETWORK_SHARE -> WebDavPage.of(source, credentials)?.let { page ->
                // Same walk, same frontier, other transport: a WebDAV folder is a share too.
                val fetched = page.walk(source.id, pins)
                smbFrontiers[source.id] = fetched.queue
                fetched.slice
            } ?: SmbPage.of(source, credentials)?.let { page ->
                val fetched = SmbContributor.page(
                    source.id,
                    SmbClient(page.address),
                    page.address,
                    queue = listOf(page.address.path),
                )
                // Learned here, where the walk's first page stops, for the same reason the
                // catalogue branch above keeps its `next` link: the continuation resumes
                // from the folders this page left unlisted. Thrown away before, so the
                // first continuation page fell back to the share's root and walked it
                // again -- `ServerLibrary.Reading.smbQueues` says what that cost.
                smbFrontiers[source.id] = fetched.queue
                fetched.slice
            }

            // Already in the library: its files are what the scan walks.
            SourceKind.LOCAL_FOLDER -> null

            SourceKind.KOMGA_SERVER -> KomgaSourcePage.of(source, credentials)?.let { page ->
                KomgaContributor.slice(source.id, KomgaClient(page.address, pins))
            }

            SourceKind.AUDIOBOOKSHELF_SERVER -> AudiobookshelfSourcePage.of(source, credentials)?.let { page ->
                AudiobookshelfContributor.slice(source.id, page.account, AudiobookshelfClient(pins))
            }
        }

    /**
     * Writes this server's collections and reading lists down, so Home can show them without
     * the reader opening Shelves first.
     *
     * `home-screen` forbids Home from asking a server, so a server's shelf reaches it only as a
     * [RememberedShelf]. This read is already talking to the server; the two extra requests
     * cost one round trip each. A request that fails is a request that did not answer, and
     * [HomeShelfIndex.remembering] keeps what was remembered for it.
     */
    private suspend fun rememberShelves(
        source: Source,
        address: app.storyarc.core.kavita.KavitaAddress,
        client: KavitaClient,
        preferences: LibraryPreferences?,
    ) {
        if (preferences == null) return
        val page = KavitaPage(source.id.toString(), source.displayName, address)
        val collections = runCatching { client.collections() }.getOrNull()?.map {
            ServerShelf(page, it.id, it.title, isList = false, chosenCover = it.coverImageLocked)
        }
        val lists = runCatching { client.readingLists() }.getOrNull()?.map {
            ServerShelf(page, it.id, it.title, isList = true, chosenCover = it.coverImageLocked)
        }
        if (collections == null && lists == null) return
        val previous = RememberedShelf.of(preferences.rememberedShelves())
        preferences.saveRememberedShelves(
            RememberedShelf.tokens(HomeShelfIndex.remembering(source.id, collections, lists, previous)),
        )
    }

    /** A source that refused, or was never configured, gave nothing and held nothing back. */
    private fun SourceSlice?.orEmpty(): SourceSlice = this ?: SourceSlice.none

    /**
     * A cover for a row with nothing on disk.
     *
     * Every cover before this one came out of the publication's own file, so a row a
     * server supplied had none: the library has no location for it and the resolver
     * returned null. The server is asked instead, through the client rather than an image
     * loader, because Kavita's image routes want the reader's key and a loader has nowhere
     * to put one.
     */
    suspend fun cover(
        publication: Publication,
        sources: List<Source>,
        credentials: CredentialStore?,
        pins: CertificatePins,
    ): Bitmap? {
        val remote = publication.identity.serverIdentifier ?: return null
        val source = sources.firstOrNull { it.id == remote.sourceId } ?: return null
        return when {
            remote.remoteId.startsWith(CHAPTER) -> kavitaCover(remote.remoteId, source, credentials)
            remote.remoteId.startsWith(OPDS) -> opdsCover(remote.remoteId, source, credentials, pins)
            remote.remoteId.startsWith(ServerBookKeep.BOOK) -> serverBookCover {
                KomgaSourcePage.of(source, credentials)?.let {
                    KomgaClient(it.address, pins).bookCover(remote.remoteId.removePrefix(ServerBookKeep.BOOK))
                }
            }
            remote.remoteId.startsWith(ServerBookKeep.ABS) -> serverBookCover {
                AudiobookshelfSourcePage.of(source, credentials)?.let {
                    AudiobookshelfClient(pins).cover(it.account, remote.remoteId.removePrefix(ServerBookKeep.ABS))
                }
            }
            else -> null
        }
    }

    /** A Komga or Audiobookshelf row's artwork, fetched through its server. */
    private suspend fun serverBookCover(fetch: suspend () -> ByteArray?): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { fetch()?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()
    }

    private suspend fun kavitaCover(remoteId: String, source: Source, credentials: CredentialStore?): Bitmap? {
        val chapter = remoteId.removePrefix(CHAPTER).toIntOrNull() ?: return null
        val address = KavitaPage.of(source, credentials)?.address ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val bytes = KavitaClient(address).chapterCover(chapter)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
        }
    }

    /**
     * An OPDS row's artwork, fetched through the catalogue it came from. [OpdsContributor]
     * keeps no acquisition address -- such a link can carry a key in its query -- so the
     * entry is found again by the id the row was filed under, through the origin-bound
     * client [OpdsContributor.client] already builds. 11.7 / D29: an unreachable catalogue
     * answers nothing here, same as it answers nothing to the read that fills the shelf.
     */
    private suspend fun opdsCover(
        remoteId: String,
        source: Source,
        credentials: CredentialStore?,
        pins: CertificatePins,
    ): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val page = CataloguePage.of(source, credentials) ?: return@runCatching null
            val client = OpdsContributor.client(page, pins)
            val feed = client.feed(page.url, page.credential)
            val url = feed.publications.firstOrNull { "opds:${it.id}" == remoteId }
                ?.let { it.thumbnail ?: it.cover }
                ?: return@runCatching null
            val bytes = client.bytes(url, page.credential)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    /** What a chapter's remote id is prefixed with. See [KavitaContributor.publication]. */
    const val CHAPTER = "chapter:"

    /** What an OPDS row's remote id is prefixed with. See [OpdsContributor.publication]. */
    const val OPDS = "opds:"

    /**
     * [cover], plus the caching every other cover in the library already gets.
     *
     * Here rather than in the view model because that file is over its line cap and may
     * not grow: the rule is in `scripts/line-cap.mjs`, and paying for a new feature by
     * deleting an existing explanation would be the wrong way to satisfy it.
     */
    suspend fun cachedCover(
        publication: Publication,
        sources: List<Source>,
        credentials: CredentialStore?,
        pins: CertificatePins,
        into: MutableMap<String, Bitmap>,
        store: (Bitmap) -> Unit,
    ): Bitmap? = cover(publication, sources, credentials, pins)?.also {
        store(it)
        into[publication.id] = it
    }
}
