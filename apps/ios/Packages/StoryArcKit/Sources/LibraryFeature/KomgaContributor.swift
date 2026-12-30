import Foundation
import Komga
import StoryArcCore

/// What a Komga server puts in the library.
///
/// `library-browsing` requires one library over every source, and `komga-server` says the
/// titles of a configured server join it. A book is the publication, as a Kavita chapter is: it
/// is what a reader opens, and the book's own id is what a download and a position key on.
///
/// **The first read is a slice.** The first ``firstSlice`` series, in the server's own order,
/// and their first page of books. What is not in it stays reachable through the server's own
/// browser. Android's `KomgaContributor` is its twin.
enum KomgaContributor {

    /// How many series the first read of a server takes: one request for the list, then one
    /// for the books of each. A starting value chosen to be re-chosen.
    static let firstSlice = 30

    static func slice(source: UUID, client: KomgaClient) async throws -> SourceSlice {
        let listed = try await client.series()
        let series = listed.content.filter { !$0.deleted }
        var found: [Publication] = []
        var failure: Error?
        let asked = series.prefix(firstSlice)
        var failed = 0
        for each in asked {
            // A series whose books cannot be read is skipped rather than failing the round.
            let books: KomgaPage<KomgaBook>
            do { books = try await client.books(seriesId: each.id) } catch {
                failed += 1
                failure = failure ?? error
                continue
            }
            found += books.content
                .filter { !$0.deleted && $0.isServable }
                .map { publication(source: source, series: each, book: $0) }
        }
        // Every series refusing is the server failing, not an empty library.
        if let failure, failed == asked.count { throw failure }
        return SourceSlice(publications: found, holdsMore: listed.hasMore || series.count > firstSlice)
    }

    /// One book as a row in the library. No path: nothing is on disk, so the row needs its source.
    ///
    /// The identity is the one ``KomgaOrigin`` gives a downloaded copy, so the copy and the row
    /// are one publication.
    static func publication(source: UUID, series: KomgaSeries, book: KomgaBook) -> Publication {
        Publication(
            identity: PublicationIdentity(
                serverIdentifier: .init(sourceID: source, remoteID: "book:\(book.id)")
            ),
            format: format(book.media.mediaType),
            displayTitle: book.title,
            series: series.title,
            number: book.metadata.number.isEmpty ? nil : book.metadata.number,
            origin: .authoritative,
            pageCount: book.media.pagesCount > 0 ? book.media.pagesCount : nil,
            sourceID: source
        )
    }

    /// Komga says "zip" or "rar", not which comic archive, so those file as CBZ and CBR until
    /// downloaded. A format the filter cannot show would hide the server from a reader who filters.
    private static func format(_ mediaType: String) -> PublicationFormat {
        if let known = PublicationFormat(mediaType: mediaType) { return known }
        return mediaType.lowercased().contains("rar") ? .cbr : .cbz
    }
}
