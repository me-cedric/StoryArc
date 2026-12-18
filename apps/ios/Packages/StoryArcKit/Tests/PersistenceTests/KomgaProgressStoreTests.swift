import Foundation
import Testing

@testable import Komga
@testable import Persistence

/// The held-write queue and the origin notes. Android's `KomgaProgressStoreTest` asserts the same.
@Suite("Komga progress store")
struct KomgaProgressStoreTests {
    private func store() -> KomgaProgressStore {
        KomgaProgressStore(defaults: UserDefaults(suiteName: "komga-\(UUID().uuidString)") ?? .standard)
    }

    private func origin(_ source: String, _ book: String = "b1") -> KomgaOrigin {
        KomgaOrigin(sourceId: source, bookId: book, pages: 20)
    }

    @Test("The same book on two servers holds twice, and the latest write for one book wins")
    func keyedByServerAndBook() {
        let store = store()
        store.hold(KomgaUnsent(origin: origin("s1"), page: 3))
        store.hold(KomgaUnsent(origin: origin("s2"), page: 4))
        store.hold(KomgaUnsent(origin: origin("s1"), page: 9))
        #expect(store.unsent().map(\.page).sorted { ($0 ?? 0) < ($1 ?? 0) } == [4, 9])
    }

    @Test("A flush drops what was delivered and keeps a write made while it ran")
    func sentDropsWhatWasDelivered() {
        let store = store()
        let first = KomgaUnsent(origin: origin("s1"), page: 3)
        store.hold(first)
        store.hold(KomgaUnsent(origin: origin("s1"), page: 5))
        store.sent([first])
        #expect(store.unsent().map(\.page) == [5])
        store.drop(first.key)
        #expect(store.unsent().isEmpty)
    }

    @Test("An origin is found by publication and by book, and goes with its source")
    func origins() {
        let store = store()
        store.remember(origin("s1"), for: "path:/a")
        store.remember(origin("s2", "b2"), for: "path:/b")
        #expect(store.origin(of: "path:/a")?.bookId == "b1")
        #expect(store.publication(forBook: "b2", on: "s2") == "path:/b")
        #expect(store.publication(forBook: "b2", on: "s1") == nil)
        store.forget(source: "s1")
        #expect(store.origin(of: "path:/a") == nil && store.origin(of: "path:/b") != nil)
    }
}
