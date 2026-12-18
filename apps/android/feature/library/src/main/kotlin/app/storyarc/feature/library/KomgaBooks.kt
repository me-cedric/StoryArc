package app.storyarc.feature.library

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.storyarc.core.format.PublicationIndexer
import app.storyarc.core.komga.KomgaAddress
import app.storyarc.core.komga.KomgaBook
import app.storyarc.core.komga.KomgaError
import app.storyarc.core.komga.KomgaExchange
import app.storyarc.core.komga.KomgaPage
import app.storyarc.core.model.Publication
import app.storyarc.core.model.PublicationFormat
import app.storyarc.core.model.ReadingProgress
import app.storyarc.core.persistence.KomgaOrigin
import app.storyarc.core.persistence.KomgaProgressStore
import app.storyarc.core.persistence.ProgressStore
import app.storyarc.core.persistence.serverIdentifier
import java.util.UUID

/** A paged list from a Komga server: the next page is asked for when the reader reaches the end. */
internal class KomgaPager<T>(
    private val id: (T) -> String,
    private val fetch: suspend (Int) -> KomgaPage<T>,
) {
    var items by mutableStateOf<List<T>>(emptyList())
        private set
    var hasLoaded by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(true)
        private set
    var failure by mutableStateOf<Throwable?>(null)
        private set

    private var next = 0
    private var isLoading = false

    suspend fun loadNext() {
        if (!hasMore || isLoading) return
        isLoading = true
        try {
            val page = fetch(next)
            // A server that shifted between two pages can repeat a row. A list never shows one twice.
            val known = items.map(id).toSet()
            items = items + page.content.filter { id(it) !in known }
            next += 1
            hasMore = page.hasMore
            failure = null
        } catch (error: KomgaError) {
            failure = error
        } catch (error: java.io.IOException) {
            failure = error
        } finally {
            isLoading = false
            hasLoaded = true
        }
    }

    suspend fun reload() {
        items = emptyList()
        next = 0
        hasMore = true
        hasLoaded = false
        failure = null
        loadNext()
    }
}

/** What the reader sees of a book's state, and which book "Continue" means. */
internal object KomgaBooks {
    enum class ReadState { UNREAD, IN_PROGRESS, READ }

    fun state(book: KomgaBook): ReadState {
        val progress = book.readProgress ?: return ReadState.UNREAD
        return when {
            progress.completed -> ReadState.READ
            progress.page > 0 -> ReadState.IN_PROGRESS
            else -> ReadState.UNREAD
        }
    }

    /** The first book not yet read that the server can serve. Only the books loaded are considered. */
    fun continueTarget(books: List<KomgaBook>): KomgaBook? =
        books.firstOrNull { state(it) != ReadState.READ && it.isServable }
}

/** The one sentence a failure becomes. A refused credential asks for a new one; anything else is grey. */
internal object KomgaMessage {
    fun of(context: Context, error: Throwable, source: String): String = when (error) {
        KomgaError.Unauthorized -> context.getString(R.string.source_unauthorized_refused_body, source)
        else -> context.getString(R.string.source_offline_body, source)
    }

    /** A 404 on read lists or collections says this server cannot list them, at that screen only. */
    fun ofLists(context: Context, error: Throwable, source: String): String =
        if (error is KomgaError.RouteMissing) context.getString(R.string.komga_lists_unsupported) else of(context, error, source)
}

/**
 * Getting a Komga book onto the device, through the download queue.
 *
 * Opening and keeping both go through [DownloadQueue.fetchChapter], so a landed file is a download
 * and its credential travels with the transfer. Opening also leaves the note the app reads when the
 * reader closes, and seeds the position from the server on a first open.
 */
internal class KomgaOpening(
    private val context: Context,
    private val address: KomgaAddress,
    private val sourceId: UUID,
    private val store: KomgaProgressStore,
    private val progress: ProgressStore?,
    private val queue: DownloadQueue,
) {
    sealed interface Result {
        data class Opened(val publication: Publication, val path: String) : Result
        data object NotSent : Result
        data object Unreadable : Result
    }

    suspend fun fetch(book: KomgaBook, series: String): Result {
        val file = queue.fetchChapter(
            id = downloadId(book.id, sourceId),
            title = book.title,
            remote = address.fileUrl(book.id),
            sourceId = sourceId,
            credential = address.credential,
            seriesHint = series,
        ) ?: return Result.NotSent
        val indexed = runCatching { PublicationIndexer.index(file, catalogueSeries = series) }.getOrNull()
            ?: return Result.Unreadable
        val origin = KomgaOrigin(sourceId.toString(), book.id, book.media.pagesCount)
        val publication = indexed.copy(
            sourceId = sourceId,
            identity = indexed.identity.recordingServer(origin.serverIdentifier),
        )
        store.remember(publication.id, origin)
        seed(publication, book)
        return Result.Opened(publication, file.absolutePath)
    }

    private suspend fun seed(publication: Publication, book: KomgaBook) {
        val server = book.readProgress ?: return
        if (progress == null || server.completed) return
        val existing = progress.progress(publication.identity)
        val position = KomgaExchange.openSeed(
            server.page, book.media.pagesCount, existing, reflowable = publication.format == PublicationFormat.EPUB && !publication.isFixedLayout,
        ) ?: return
        progress.save(
            KomgaExchange.settled(
                ReadingProgress(publication.identity, position, updatedAtEpochMillis = System.currentTimeMillis()),
            ),
        )
    }

    companion object {
        fun downloadId(bookId: String, sourceId: UUID): String = "komga:$sourceId:$bookId"
    }
}
