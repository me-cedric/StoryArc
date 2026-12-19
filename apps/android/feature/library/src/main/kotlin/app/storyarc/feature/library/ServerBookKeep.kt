package app.storyarc.feature.library

import android.content.Context
import app.storyarc.core.audiobookshelf.AbsError
import app.storyarc.core.audiobookshelf.AudiobookshelfClient
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.komga.KomgaClient
import app.storyarc.core.komga.KomgaError
import app.storyarc.core.model.Download
import app.storyarc.core.model.DownloadFailure
import app.storyarc.core.model.Publication
import app.storyarc.core.model.SourceRegistry
import app.storyarc.core.persistence.CredentialStore
import app.storyarc.core.persistence.KomgaProgressStore
import java.io.IOException
import java.util.UUID

/**
 * Keeping a book of a Komga or an Audiobookshelf server that the library only lists.
 *
 * Such a row has no file, so the reader keeps it, and the keep takes the steps the server's own
 * browser takes: the download queue for Komga, the gathered folder for Audiobookshelf. iOS's
 * `ServerBookRoute` and `keepServerBook` are the same.
 */
internal object ServerBookKeep {
    /** What a Komga row's remote id is prefixed with. See [KomgaContributor.publication]. */
    const val BOOK = "book:"

    /** What an Audiobookshelf row's remote id is prefixed with. See [AudiobookshelfContributor.publication]. */
    const val ABS = "abs:"

    /** What a server's answer is called in a download record. */
    internal fun reason(error: Throwable): DownloadFailure = when (error) {
        is KomgaError.RouteMissing, is AbsError.NotFound -> DownloadFailure.Http(404)
        is KomgaError.Http -> DownloadFailure.Http(error.status)
        is KomgaError.Unauthorized, is AbsError.Refused -> DownloadFailure.Unauthorized
        is IOException -> CatalogueMessages.reaching(error)
        else -> DownloadFailure.Unreachable
    }

    fun isServerBook(remoteId: String): Boolean = remoteId.startsWith(BOOK) || remoteId.startsWith(ABS)

    /** Whether the page can offer to keep this row: a server book whose source [isReachable] says holds its secret. */
    internal fun canKeep(publication: Publication, isReachable: (UUID) -> Boolean): Boolean {
        val server = publication.identity.serverIdentifier ?: return false
        return isServerBook(server.remoteId) && isReachable(server.sourceId)
    }

    /** The id a keep of this row leaves its record under, which is where the page reads a failure. */
    internal fun recordId(publication: Publication): String? {
        val server = publication.identity.serverIdentifier ?: return null
        return when {
            server.remoteId.startsWith(BOOK) ->
                KomgaOpening.downloadId(server.remoteId.removePrefix(BOOK), server.sourceId)
            server.remoteId.startsWith(ABS) -> publication.id
            else -> null
        }
    }

    /**
     * The queue's id for what it kept, which is what an undo takes back. Null when the server did
     * not hand it over; a failure is then a failed record in the queue, which is where the reader
     * reads why. [onKept] puts what landed into the row it came from.
     */
    suspend fun keep(
        context: Context,
        publication: Publication,
        registry: SourceRegistry,
        credentials: CredentialStore?,
        queue: DownloadQueue,
        pins: CertificatePins,
        onKept: (Publication, String) -> Unit = { _, _ -> },
    ): String? {
        val server = publication.identity.serverIdentifier ?: return null
        val source = registry[server.sourceId] ?: return null
        val app = context.applicationContext
        fun fail(id: String, remote: String, reason: DownloadFailure): String? {
            queue.recordFailure(
                Download(id = id, sourceId = source.id, title = publication.displayTitle, remote = remote, mediaType = ""),
                reason,
            )
            return null
        }
        if (server.remoteId.startsWith(BOOK)) {
            val address = KomgaSourcePage.of(source, credentials)?.address ?: return null
            val bookId = server.remoteId.removePrefix(BOOK)
            val id = KomgaOpening.downloadId(bookId, source.id)
            val remote = runCatching { address.fileUrl(bookId) }.getOrNull() ?: return null
            val book = try {
                KomgaClient(address, pins).book(bookId)
            } catch (error: IOException) {
                return fail(id, remote, reason(error))
            }
            val opening = KomgaOpening(app, address, source.id, KomgaProgressStore.open(app), null, queue)
            return when (val result = opening.fetch(book, publication.series.orEmpty())) {
                is KomgaOpening.Result.Opened -> id.also { onKept(result.publication, result.path) }
                KomgaOpening.Result.NotSent -> null // the queue has recorded why
                KomgaOpening.Result.Unreadable -> fail(id, remote, DownloadFailure.Unreadable)
            }
        }
        val account = AudiobookshelfSourcePage.of(source, credentials)?.account ?: return null
        val client = AudiobookshelfClient(pins)
        val serverUrl = account.address
        val item = try {
            client.item(account, server.remoteId.removePrefix(ABS))
        } catch (error: AbsError) {
            return fail(publication.id, serverUrl, reason(error))
        }
        // A session of its own: a book kept from the library reports once it is opened from the browser.
        val opening = AudiobookshelfOpening(app, account, source.id, queue, null, client, AudiobookshelfSession { client })
        return when (val result = opening.fetch(item)) {
            is AudiobookshelfOpening.Result.Opened -> publication.id.also { onKept(result.publication, result.path) }
            AudiobookshelfOpening.Result.NotSent -> fail(publication.id, serverUrl, DownloadFailure.Unreachable)
            AudiobookshelfOpening.Result.Unreadable -> fail(publication.id, serverUrl, DownloadFailure.Unreadable)
        }
    }
}
