package app.storyarc.feature.library

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.OpdsClient
import app.storyarc.core.format.ChunkedCopy
import app.storyarc.core.format.PublicationAccess
import app.storyarc.core.model.BulkSelection
import app.storyarc.core.model.Download
import app.storyarc.core.model.Publication
import app.storyarc.core.model.PublicationFormat
import app.storyarc.core.model.SourceRegistry
import app.storyarc.core.persistence.CredentialStore
import app.storyarc.core.persistence.DownloadStore
import app.storyarc.core.persistence.KavitaProgressStore
import java.io.File
import java.io.InputStream
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Downloading, for a publication that is already a file.
 *
 * `collections-and-reading-lists` asks for a selection to be downloaded and for the app to
 * state "the item count and total size before starting". Everything in the library came off
 * a folder the reader picked, so there is nothing to fetch -- but a picked folder is exactly
 * the thing that goes away. [LibraryViewModel.unavailableFolders] exists because it does: a
 * card comes out, a tree permission is revoked, and the shelf empties. `offline-downloads`
 * promises that what has been downloaded stays readable, and this is how a local publication
 * earns that promise: its bytes are copied into the app's own download store, recorded like
 * any other download, and are then visible, countable and removable in Settings.
 *
 * The same act as the app layer's `keepForOffline`, which does this for one publication on
 * an unreachable share. This is that path applied to a set. iOS's `KeepOffline.swift` is the
 * same file.
 */
internal object KeepOffline {

    /**
     * Which publications already have a copy of their own.
     *
     * Read when the reader asks rather than held: it is wanted twice in a confirmation and
     * never during a redraw, and a cached copy would disagree with Settings the moment a
     * download was removed there.
     */
    fun kept(store: DownloadStore): Set<String> = store.library().downloads.map { it.id }.toSet()

    /**
     * What a selection weighs, for the confirmation that has to state a size.
     *
     * The file where there is one, and the size the *server* stated where there is not --
     * `offline-downloads` 6.4. A catalogue-only member has no file to measure, so a group of
     * ten of them was confirmed as weighing nothing and then fetched hundreds of megabytes.
     *
     * **A share row's size is the one the share stated**, for the same reason -- task 7.7.
     * [weigh] answers nought for an `smb://` address, because those bytes are not on this
     * device to measure, and a member counted at nought quotes a reader a total the copy then
     * exceeds. `SmbContributor` reads that length from the share's own directory entry, which
     * costs nothing.
     *
     * Still nothing for a publication neither the filesystem, the catalogue nor the share can
     * measure, rather than a guess: the requirement is that a size is *shown*, and an invented
     * one is worse than a short one.
     */
    fun bytesOnDisk(
        resolver: ContentResolver,
        publications: List<Publication>,
        locate: (Publication) -> String?,
    ): Long = publications.sumOf { publication ->
        val measured = locate(publication)?.let { weigh(resolver, it) } ?: 0L
        if (measured > 0L) measured else publication.fileSize ?: 0L
    }

    /** Copies a whole selection into the download store, and reports what it copied. */
    suspend fun keep(
        resolver: ContentResolver,
        store: DownloadStore,
        publications: List<Publication>,
        selection: Set<String>,
        locate: (Publication) -> String?,
        /** The app-level queue, the only writer of [store]. Null only where none exists. */
        queue: DownloadQueue? = null,
        /** Where a catalogue-only member's source is found, to resolve it before queueing. */
        registry: SourceRegistry = SourceRegistry(),
        credentials: CredentialStore? = null,
        /** Where a Kavita chapter's keep reads its stores. Null leaves chapters unqueued. */
        context: Context? = null,
        /** Where a Kavita chapter's origin is resolved from, which is what names its series. */
        kavita: KavitaProgressStore? = null,
        /** The pins a Komga or Audiobookshelf keep talks to its server with. */
        pins: CertificatePins = CertificatePins(),
        /** Puts a kept server book into the row it came from. */
        onKept: (Publication, String) -> Unit = { _, _ -> },
    ): Set<String> {
        val wanted = BulkSelection.downloading(selection, kept(store))
        store.prepare()

        val copied = mutableSetOf<String>()
        for (publication in publications) {
            if (publication.id !in wanted) continue
            // A folder of images has no single file to copy, and saying so by skipping it
            // beats copying a directory the reader never asked about.
            if (publication.format == PublicationFormat.IMAGE_FOLDER) continue
            val path = locate(publication)
            if (path != null) {
                val bytes = copy(resolver, store, publication, path) ?: continue
                record(store, publication, path, bytes, queue)
                copied += publication.id
                continue
            }
            // No local file: a unified-shelf row for a source this device has never
            // fetched from. `collections-and-reading-lists`' bulk download "queues them
            // per offline-downloads" -- this is that queueing, for the member kind the
            // copy above cannot reach at all.
            if (queue == null) continue
            // Both remote member kinds, not just one -- `offline-downloads` 6.4. A Kavita
            // chapter's remote identifier carries nothing past its id, so [enqueueRemote]'s
            // feed lookup never matched one and every chapter in a group was silently left
            // out. [enqueueKavitaChapter] rebuilds the chapter and series from the origin the
            // device already recorded, which is what made the second kind reachable.
            val remote = publication.identity.serverIdentifier?.remoteId.orEmpty()
            val queued = when {
                isKavitaChapter(publication) && context != null ->
                    enqueueKavitaChapter(context, publication, registry, kavita, credentials, queue)
                ServerBookKeep.isServerBook(remote) && context != null ->
                    ServerBookKeep.keep(context, publication, registry, credentials, queue, pins, onKept)
                else -> enqueueRemote(publication, registry, credentials, queue)
            }
            queued?.let { copied += it }
        }
        return copied
    }

    /**
     * Whether a member with no local file is a Kavita chapter rather than a catalogue entry.
     *
     * `KavitaContributor` writes `chapter:<id>` onto the row's identity and [OpdsContributor]
     * writes `opds:<id>`, which is the whole of the difference -- and the whole of why one
     * route cannot serve both: a chapter's identifier carries nothing an OPDS feed can match.
     *
     * Internal rather than private so the choice can be asserted without a server of either
     * kind, neither of which answers in a host test. The same reason `kavitaKeepRoute` has a
     * pure overload.
     */
    internal fun isKavitaChapter(publication: Publication): Boolean =
        publication.identity.serverIdentifier?.remoteId?.startsWith("chapter:") == true

    /**
     * Queues a catalogue-only member for download, resolving its OPDS acquisition fresh.
     *
     * [OpdsContributor] deliberately keeps no acquisition URL on the row -- an OPDS
     * acquisition link can carry a key in its query, and `sources` forbids a cached
     * catalogue holding a credential -- so the feed is read again, once, to find the one
     * entry this row names. A member whose source is unreachable, or whose entry a later
     * feed no longer lists, is left out rather than failing the rest of the selection.
     * Returns the queue's id for what it queued, which is what the undo takes back.
     *
     * Kavita's chapters are not reached here -- [enqueueKavitaChapter] is the sibling that
     * reaches them, from the origin the device already recorded rather than from a feed.
     */
    private suspend fun enqueueRemote(
        publication: Publication,
        registry: SourceRegistry,
        credentials: CredentialStore?,
        queue: DownloadQueue,
    ): String? {
        val server = publication.identity.serverIdentifier ?: return null
        val source = registry[server.sourceId] ?: return null
        val page = CataloguePage.of(source, credentials) ?: return null
        val feed = runCatching {
            OpdsClient(CertificatePins(), page.origin).feed(page.url, page.credential)
        }.getOrNull() ?: return null
        val (entry, acquisition) = RemoteMemberResolution.opdsEntry(server.remoteId, feed) ?: return null
        return RemoteMemberResolution.enqueue(entry, acquisition, server.sourceId, queue)
    }

    /**
     * Forgets copies this made, deleting the files with them. Through `cancel`, because a
     * member [keep] queued from its catalogue can still be running.
     */
    fun forget(store: DownloadStore, ids: Set<String>, queue: DownloadQueue? = null) {
        if (queue != null) return ids.forEach(queue::cancel)
        var library = store.library()
        for (id in ids) {
            val download = library[id] ?: continue
            // The directory, so bytes written under any earlier naming go too.
            store.remove(download)
            library = library.removing(id)
        }
        store.save(library)
    }

    /**
     * Puts one publication's bytes beside the other downloads.
     *
     * Named by identity, deliberately, and not by the title: Settings deletes a download by
     * looking for the file under the identity, so a copy filed under its title is a copy
     * that can be forgotten but not deleted.
     */
    private suspend fun copy(
        resolver: ContentResolver,
        store: DownloadStore,
        publication: Publication,
        path: String,
    ): Long? = withContext(Dispatchers.IO) {
        // A folder of images has no media type and is not one file, so there is nothing
        // here to copy. It is also already on the device, which is what this exists for.
        val mediaType = publication.format.mediaType ?: return@withContext null
        // The same three inputs the record below carries, so the copy is written where
        // a later removal will look for it.
        val target = store.location(publication.id, mediaType, publication.displayTitle)
        store.prepare(target)
        runCatching {
            // Replaced rather than refused: a copy left behind by a removal that only got
            // half way is not a reason to tell the reader their comic cannot be kept.
            target.delete()
            // **A share is a location and not a file**, and no stream this process can open
            // reads one: `smb://` is an address the share client answers a range at a time, so
            // [open] returned null and a share member was skipped here without a word. That is
            // the second half of task 7.7, and this is its decision written down -- a share
            // member takes the chunked-copy route and the queue records what landed, rather
            // than [DownloadQueue] gaining a share transport. That queue moves bytes with
            // `OpdsClient` over HTTP and cannot fetch an `smb://` address; teaching it one
            // would be a second copy loop beside [ChunkedCopy] and would point this module's
            // download path at the SMB client, which is the dependency `PublicationAccess`'s
            // scheme registry exists to avoid. It is also the route the single
            // keep-for-offline action already takes for the same bytes.
            val share = PublicationAccess.remoteSource(path)
            if (share != null) {
                ChunkedCopy.copy(share, target)
            } else {
                open(resolver, path)?.use { source ->
                    target.outputStream().use { source.copyTo(it) }
                } ?: return@runCatching null
            }
            target.length()
        }.getOrNull()
    }

    /** Writes the record that makes the copy a download rather than a stray file. */
    private fun record(
        store: DownloadStore,
        publication: Publication,
        path: String,
        bytes: Long,
        queue: DownloadQueue?,
    ) {
        // The copy would not exist without one; `copy` refuses before reaching here.
        val mediaType = publication.format.mediaType ?: return
        val download = Download(
            id = publication.id,
            sourceId = publication.sourceId,
            title = publication.displayTitle,
            // Where it came from, which for this one is the reader's own folder.
            remote = path,
            mediaType = mediaType,
            state = Download.State.Finished,
            expectedBytes = bytes,
            downloadedBytes = bytes,
            completedAt = Date(),
        )
        // Through the app-level queue, the only writer of the store -- dl-core 1.1.
        if (queue != null) queue.record(download) else store.save(store.library().queueing(download))
    }

    /**
     * The bytes behind a library publication.
     *
     * A document tree and a plain path, and nothing else. A publication read off a share is
     * kept offline by the app layer, which already holds the connection -- reading a remote
     * file through here would mean holding all of it in memory to write it back out.
     */
    private fun open(resolver: ContentResolver, path: String): InputStream? = when {
        PublicationAccess.isRemote(path) -> null
        PublicationAccess.isDocument(path) -> resolver.openInputStream(Uri.parse(path))
        else -> File(path).takeIf { it.isFile }?.inputStream()
    }

    private fun weigh(resolver: ContentResolver, path: String): Long = when {
        PublicationAccess.isRemote(path) -> 0L
        PublicationAccess.isDocument(path) -> runCatching {
            resolver.openAssetFileDescriptor(Uri.parse(path), "r")?.use { it.length }
        }.getOrNull()?.takeIf { it >= 0 } ?: 0L

        else -> File(path).takeIf { it.isFile }?.length() ?: 0L
    }

    private fun extensionOf(mediaType: String): String =
        PublicationFormat.ofMediaType(mediaType)?.name?.lowercase() ?: "bin"
}
