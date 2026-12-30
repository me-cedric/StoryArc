import Foundation
import StoryArcCore
import Testing

@testable import Persistence

/// The count the activity indicator shows: plain positions only, never a mark or a list edit.
/// Case for case with Android's `HeldPositionsTest`.
@Suite("Held reading positions")
struct HeldPositionsTests {
    private func store() -> KavitaProgressStore {
        KavitaProgressStore(defaults: UserDefaults(suiteName: "held-\(UUID().uuidString)") ?? .standard)
    }

    private func origin(_ chapter: Int) -> KavitaOrigin {
        KavitaOrigin(sourceId: "server-a", libraryId: 1, seriesId: 7, volumeId: 3, chapterId: chapter)
    }

    @Test("Only plain positions are counted")
    func plainPositionsOnly() {
        let store = store()
        #expect(store.heldPositions() == 0)
        store.hold(KavitaUnsent(origin: origin(1), page: 5))
        store.hold(KavitaUnsent(origin: origin(2), page: 1))
        store.hold(KavitaUnsent(origin: origin(3), page: 1, mark: true))
        store.hold(KavitaUnsent(origin: origin(4), page: 0, listID: 7))
        #expect(store.heldPositions() == 2)
    }

    @Test("A position sent leaves the count")
    func sentLeaves() {
        let store = store()
        let held = KavitaUnsent(origin: origin(1), page: 5)
        store.hold(held)
        store.sent([held])
        #expect(store.heldPositions() == 0)
    }
}
