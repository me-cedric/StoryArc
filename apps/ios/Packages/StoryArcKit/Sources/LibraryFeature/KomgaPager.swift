internal import Foundation

internal import Komga

/// One Komga list, read a page at a time as the reader nears its end.
///
/// `komga-server`: a long list asks for the next page when the reader reaches the end, and
/// never for the whole server in one request. A failed page keeps what arrived and asks for
/// the same page again on the next call. Android's `KomgaPager` is the same type.
@Observable
@MainActor
final class KomgaPager<Element: Decodable & Sendable & Identifiable> where Element.ID == String {
    private(set) var items: [Element] = []
    private(set) var hasLoaded = false
    private(set) var hasMore = true
    private(set) var failure: (any Error)?

    private var next = 0
    private var isLoading = false
    private let fetch: @Sendable (Int) async throws -> KomgaPage<Element>

    init(fetch: @escaping @Sendable (Int) async throws -> KomgaPage<Element>) {
        self.fetch = fetch
    }

    func loadNext() async {
        guard hasMore, !isLoading else { return }
        isLoading = true
        defer { isLoading = false }
        do {
            let page = try await fetch(next)
            // A server that shifted between two pages can repeat a row. A list never shows one twice.
            let known = Set(items.map(\.id))
            items += page.content.filter { !known.contains($0.id) }
            next += 1
            hasMore = page.hasMore
            failure = nil
        } catch {
            failure = error
        }
        hasLoaded = true
    }

    /// Starts over, for a pull to refresh.
    func reload() async {
        items = []
        next = 0
        hasMore = true
        hasLoaded = false
        failure = nil
        await loadNext()
    }
}
