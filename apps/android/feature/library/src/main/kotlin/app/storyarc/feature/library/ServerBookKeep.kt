package app.storyarc.feature.library

import android.content.Context
import app.storyarc.core.audiobookshelf.AudiobookshelfClient
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.komga.KomgaClient
import app.storyarc.core.model.Publication
import app.storyarc.core.model.SourceRegistry
import app.storyarc.core.persistence.CredentialStore
import app.storyarc.core.persistence.KomgaProgressStore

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

    fun isServerBook(remoteId: String): Boolean = remoteId.startsWith(BOOK) || remoteId.startsWith(ABS)

    /** The queue's id for what it kept, which is what an undo takes back. Null when the server did not hand it over. */
    suspend fun keep(
        context: Context,
        publication: Publication,
        registry: SourceRegistry,
        credentials: CredentialStore?,
        queue: DownloadQueue,
        pins: CertificatePins,
    ): String? {
        val server = publication.identity.serverIdentifier ?: return null
        val source = registry[server.sourceId] ?: return null
        val app = context.applicationContext
        if (server.remoteId.startsWith(BOOK)) {
            val address = KomgaSourcePage.of(source, credentials)?.address ?: return null
            val bookId = server.remoteId.removePrefix(BOOK)
            val book = runCatching { KomgaClient(address, pins).book(bookId) }.getOrNull() ?: return null
            val opening = KomgaOpening(app, address, source.id, KomgaProgressStore.open(app), null, queue)
            if (opening.fetch(book, publication.series.orEmpty()) !is KomgaOpening.Result.Opened) return null
            return KomgaOpening.downloadId(bookId, source.id)
        }
        val account = AudiobookshelfSourcePage.of(source, credentials)?.account ?: return null
        val client = AudiobookshelfClient(pins)
        val item = runCatching { client.item(account, server.remoteId.removePrefix(ABS)) }.getOrNull() ?: return null
        // A session of its own: a book kept from the library reports once it is opened from the browser.
        val opening = AudiobookshelfOpening(app, account, source.id, queue, null, client, AudiobookshelfSession { client })
        return if (opening.fetch(item) is AudiobookshelfOpening.Result.Opened) publication.id else null
    }
}
