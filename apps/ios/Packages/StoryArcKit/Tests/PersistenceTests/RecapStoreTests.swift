import Foundation
import StoryArcCore
import Testing

@testable import Persistence

/// `ebook-reader`, *Story so far*: the cache holds one recap for each book, and clearing
/// reading history deletes it.
@Suite("Recap store")
struct RecapStoreTests {
    private func store() throws -> RecapStore {
        RecapStore(defaults: try #require(UserDefaults(suiteName: "recap-\(UUID().uuidString)")))
    }

    @Test("A recap is found at its position, to the percent, and not elsewhere")
    func lookup() throws {
        let recaps = try store()
        recaps.save(Recap(text: "So far", isPartial: true), for: "book", at: 0.4012)
        #expect(recaps.recap(for: "book", at: 0.4049) == Recap(text: "So far", isPartial: true))
        #expect(recaps.recap(for: "book", at: 0.43) == nil)
        #expect(recaps.recap(for: "other", at: 0.4) == nil)
    }

    @Test("A new position replaces the old recap of the same book")
    func replace() throws {
        let recaps = try store()
        recaps.save(Recap(text: "A", isPartial: false), for: "book", at: 0.2)
        recaps.save(Recap(text: "B", isPartial: false), for: "book", at: 0.6)
        #expect(recaps.recap(for: "book", at: 0.2) == nil)
        #expect(recaps.recap(for: "book", at: 0.6)?.text == "B")
    }

    @Test("Clearing reading history deletes every recap")
    func clearing() async throws {
        let recaps = try store()
        recaps.save(Recap(text: "A", isPartial: false), for: "book", at: 0.2)
        let progress = try ProgressStore.inMemory(readingTime: nil, recaps: recaps)
        try await progress.clear()
        #expect(recaps.recap(for: "book", at: 0.2) == nil)
    }
}
