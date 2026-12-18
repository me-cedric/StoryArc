public import Foundation

/// A comic read one page at a time, with no archive behind it: OPDS-PSE.
///
/// The seam is the one every other container uses, so the reader, the page decoder and its
/// pixel limits are the ones an archive gets. What differs is only where a page's bytes come
/// from: one request for each page, made by `fetch`.
///
/// A page response is untrusted input. It is refused above ``maxPageBytes`` whatever the
/// transport let through, and a refusal costs that page only.
public struct PageStreamArchive: ComicArchiveReading {
    /// More than a page of a comic is, and well under what a phone can hold twice.
    public static let maxPageBytes = 32 * 1024 * 1024

    public let pages: [PageEntry]
    public let skippedPageCount = 0

    private let fetch: @Sendable (Int) async throws -> Data

    /// - Parameter fetch: the bytes of one page, counted from zero.
    public init(pageCount: Int, fetch: @escaping @Sendable (Int) async throws -> Data) {
        pages = (0..<max(pageCount, 0)).map { PageEntry(path: String(format: "%04d", $0)) }
        self.fetch = fetch
    }

    public func data(for page: PageEntry) async throws -> Data {
        guard let index = Int(page.path), pages.indices.contains(index) else {
            throw ComicArchiveError.unreadable
        }
        let data = try await fetch(index)
        guard data.count <= Self.maxPageBytes else { throw PageStreamError.tooLarge }
        return data
    }
}

public enum PageStreamError: Error, Equatable {
    /// The page answered with more bytes than ``PageStreamArchive/maxPageBytes``.
    case tooLarge
    /// The server answered with something other than a page.
    case refused(status: Int)
}
