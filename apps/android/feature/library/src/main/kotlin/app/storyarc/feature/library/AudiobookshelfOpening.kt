package app.storyarc.feature.library

import android.content.Context
import app.storyarc.core.audiobookshelf.AbsError
import app.storyarc.core.audiobookshelf.AbsItem
import app.storyarc.core.audiobookshelf.AbsOrigin
import app.storyarc.core.audiobookshelf.AbsRequest
import app.storyarc.core.audiobookshelf.AudiobookshelfClient
import app.storyarc.core.audiobookshelf.AudiobookshelfPushGate
import app.storyarc.core.audiobookshelf.AudiobookshelfSync
import app.storyarc.core.catalogue.OpdsCredential
import app.storyarc.core.format.PublicationIndexer
import app.storyarc.core.model.AudiobookshelfAccount
import app.storyarc.core.model.Publication
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingProgress
import app.storyarc.core.persistence.ProgressStore
import java.io.File
import java.nio.file.Files
import java.util.UUID

/**
 * Which downloaded Audiobookshelf books may report in this process, and to which server.
 *
 * Filled when a book is opened from the browser, and read when the player saves a position.
 * A book opened some other way has no entry and reports nothing. iOS's `AudiobookshelfSession`
 * is the same.
 */
class AudiobookshelfSession(private val client: () -> AudiobookshelfClient) {
    private data class Entry(val account: AudiobookshelfAccount, val origin: AbsOrigin, val progress: ProgressStore?)

    private val entries = mutableMapOf<String, Entry>()
    private val gate = AudiobookshelfPushGate()

    internal fun opened(
        publicationId: String,
        account: AudiobookshelfAccount,
        origin: AbsOrigin,
        progress: ProgressStore?,
        hadLocal: Boolean,
        answered: Boolean,
    ) {
        entries[publicationId] = Entry(account, origin, progress)
        gate.opened(publicationId, hadLocal, answered)
    }

    /**
     * Registers a kept book that the library opens, after asking the server where the listener got
     * to. The folder carries its own origin, so no other way of opening is needed. iOS's session
     * does this for every open.
     */
    suspend fun openedKept(publication: Publication, folder: File, account: AudiobookshelfAccount, progress: ProgressStore?) {
        val origin = AbsOrigin.read(folder) ?: return
        val local = progress?.progress(publication.identity)
        val pulled = AudiobookshelfSync.pull(client(), account, origin, publication.identity, local)
        pulled.save?.let { progress?.save(it) }
        opened(publication.id, account, origin, progress, hadLocal = local != null, answered = pulled.answered)
    }

    /** Drops the books of a removed source, so no save pushes with its token. */
    fun forget(sourceId: String) {
        entries.values.removeAll { it.origin.sourceId == sourceId }
    }

    /** Sends a saved position, once the gate allows it. A failed push is sent again by the next save. */
    suspend fun saved(publicationId: String, record: ReadingProgress) {
        val entry = entries[publicationId]?.takeIf { gate.mayPush(publicationId) } ?: return
        if (!AudiobookshelfSync.mayPush(record, entry.progress?.progress(record.identity))) return
        AudiobookshelfSync.push(client(), entry.account, entry.origin, record)
    }
}

/**
 * Getting an Audiobookshelf book onto the device, through the download queue, and into the player.
 *
 * Each audio file is one download, so it has a row, a pause and a resume like any other, and the
 * token travels with the transfer in a header. The files are then gathered in one folder, which is
 * what the player already opens as an audiobook, with the server's chapters beside them.
 */
internal class AudiobookshelfOpening(
    private val context: Context,
    private val account: AudiobookshelfAccount,
    private val sourceId: UUID,
    private val queue: DownloadQueue,
    private val progress: ProgressStore?,
    private val client: AudiobookshelfClient,
    private val session: AudiobookshelfSession,
) {
    sealed interface Result {
        data class Opened(val publication: Publication, val path: String) : Result
        data object NotSent : Result
        data object Unreadable : Result
    }

    suspend fun fetch(summary: AbsItem): Result {
        val item = try {
            client.item(account, summary.id)
        } catch (_: AbsError) {
            return Result.Unreadable
        }
        val files = item.media.audioFiles.sortedBy { it.index }
        val name = folderName(item.id)
        if (files.isEmpty() || name == null) return Result.Unreadable

        val folder = File(context.filesDir, "audiobookshelf/$sourceId/$name")
        // A folder with an origin note is a whole book; any other is the residue of a failed fetch.
        val whole = AbsOrigin.read(folder) != null
        folder.mkdirs()
        fun failed(result: Result): Result {
            if (!whole) folder.deleteRecursively()
            return result
        }
        val credential = OpdsCredential.Bearer(account.token)
        files.forEachIndexed { index, file ->
            val remote = try {
                AbsRequest.file(account, item.id, file.ino).url
            } catch (_: AbsError) {
                return failed(Result.Unreadable)
            }
            val id = downloadId(item.id, file.ino, sourceId)
            val landed = queue.fetchChapter(
                id = id,
                title = item.title,
                remote = remote,
                sourceId = sourceId,
                credential = credential,
            ) ?: return failed(Result.NotSent)
            link(landed, File(folder, "%03d-%s".format(index + 1, partName(file.metadata.filename))))
            // The folder is the book now; the part's own record would list it as a book of its own.
            queue.remove(id)
        }

        val origin = AbsOrigin.of(sourceId.toString(), item)
        origin.write(folder)
        val indexed = runCatching { PublicationIndexer.index(folder) }.getOrNull() ?: return failed(Result.Unreadable)
        val publication = indexed.copy(
            sourceId = sourceId,
            displayTitle = item.title.ifBlank { indexed.displayTitle },
            identity = indexed.identity.recordingServer(PublicationIdentity.ServerIdentifier(sourceId, "abs:${item.id}")),
        )
        val local = progress?.progress(publication.identity)
        val pulled = AudiobookshelfSync.pull(client, account, origin, publication.identity, local)
        pulled.save?.let { progress?.save(it) }
        session.opened(publication.id, account, origin, progress, hadLocal = local != null, answered = pulled.answered)
        return Result.Opened(publication, folder.absolutePath)
    }

    companion object {
        fun downloadId(itemId: String, ino: String, sourceId: UUID): String = "audiobookshelf:$sourceId:$itemId:$ino"

        /** A server id as one folder name, or null when it holds anything a path could climb with. */
        fun folderName(id: String): String? =
            id.takeIf { it.isNotEmpty() && it.all { c -> c.isLetterOrDigit() || c == '_' || c == '-' } }

        /** A file name from the server as one part of a path. */
        fun partName(name: String): String =
            name.replace('/', '_').replace('\\', '_').trimStart('.').ifBlank { "part" }

        /**
         * A hard link to the downloaded file, or a copy where the file system refuses one. Not a
         * symbolic link: the audiobook folder reader does not follow those, on purpose.
         */
        internal fun link(target: File, link: File) {
            link.delete()
            runCatching { Files.createLink(link.toPath(), target.toPath()) }
                .getOrElse { target.copyTo(link, overwrite = true) }
        }
    }
}
