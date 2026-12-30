package app.storyarc.feature.library

import app.storyarc.core.komga.KomgaBook
import app.storyarc.core.komga.KomgaClient
import app.storyarc.core.komga.KomgaSeries
import app.storyarc.core.model.MetadataOrigin
import app.storyarc.core.model.Publication
import app.storyarc.core.model.PublicationFormat
import app.storyarc.core.model.PublicationIdentity
import java.util.UUID

/**
 * What a Komga server puts in the library.
 *
 * `library-browsing` requires one library over every source, and `komga-server` says the
 * titles of a configured server join it. A book is the publication, as a Kavita chapter is:
 * it is what a reader opens, and the book's own id is what a download and a position key on.
 *
 * The first read is a slice: the first [FIRST_SLICE] series, in the server's own order, and
 * their first page of books. What is not in it stays reachable through the server's own
 * browser. iOS's `KomgaContributor` is its twin.
 */
internal object KomgaContributor {

    /**
     * How many series the first read of a server takes: one request for the list, then one
     * for the books of each. A starting value chosen to be re-chosen.
     */
    const val FIRST_SLICE = 30

    suspend fun slice(sourceId: UUID, client: KomgaClient): SourceSlice {
        val listed = client.series()
        val series = listed.content.filter { !it.deleted }
        val asked = series.take(FIRST_SLICE)
        var failure: Throwable? = null
        var failed = 0
        val found = asked.flatMap { each ->
            // A series whose books cannot be read is skipped rather than failing the round.
            val books = runCatching { client.books(each.id) }
                .onFailure { failed += 1; failure = failure ?: it }
                .getOrNull()?.content.orEmpty()
            books.filter { !it.deleted && it.isServable }.map { publication(sourceId, each, it) }
        }
        // Every series refusing is the server failing, not an empty library.
        failure?.takeIf { failed == asked.size }?.let { throw it }
        return SourceSlice(found, holdsMore = listed.hasMore || series.size > FIRST_SLICE)
    }

    /**
     * One book as a row in the library. No path: nothing is on disk, so the row needs its source.
     * The identity is the one `KomgaOrigin` gives a downloaded copy, so the copy and the row
     * are one publication.
     */
    fun publication(sourceId: UUID, series: KomgaSeries, book: KomgaBook): Publication = Publication(
        identity = PublicationIdentity(
            serverIdentifier = PublicationIdentity.ServerIdentifier(sourceId, "book:${book.id}"),
        ),
        format = format(book.media.mediaType),
        displayTitle = book.title,
        series = series.title,
        number = book.metadata.number.ifEmpty { null },
        origin = MetadataOrigin.AUTHORITATIVE,
        pageCount = book.media.pagesCount.takeIf { it > 0 },
        sourceId = sourceId,
    )

    /**
     * Komga says "zip" or "rar", not which comic archive, so those file as CBZ and CBR until
     * downloaded. A format the filter cannot show would hide the server from a reader who filters.
     */
    private fun format(mediaType: String): PublicationFormat =
        PublicationFormat.ofMediaType(mediaType)
            ?: if (mediaType.contains("rar", ignoreCase = true)) PublicationFormat.CBR else PublicationFormat.CBZ
}
