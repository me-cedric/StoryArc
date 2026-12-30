import Foundation
import Testing

@testable import LibraryFeature

/// A Home heading carries its kind, so the shelves screen opens on that section (task 5.3).
/// Case for case with Android's `ShelvesFocusTest`.
@Suite("The shelves screen opens on the section Home asked for")
struct ShelvesFocusTests {
    private func defaults() -> UserDefaults {
        let suite = "ShelvesFocusTests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite) ?? .standard
        defaults.removePersistentDomain(forName: suite)
        return defaults
    }

    @Test("A request is taken once, then it is gone")
    func takenOnce() {
        let store = defaults()
        ShelvesFocus.lists.request(in: store)
        #expect(ShelvesFocus.take(from: store) == .lists)
        #expect(ShelvesFocus.take(from: store) == nil)
    }

    @Test("No request leaves the screen at the top")
    func noRequest() {
        #expect(ShelvesFocus.take(from: defaults()) == nil)
    }

    @Test("Each section has its own id")
    func distinctIDs() {
        #expect(ShelvesFocus.collections.sectionID != ShelvesFocus.lists.sectionID)
    }

    @Test("Each Home shelves heading asks for its own kind, and the screen tags both sections")
    func wiring() throws {
        let sources = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("Sources/LibraryFeature")
        let home = try String(contentsOf: sources.appendingPathComponent("HomeScreen.swift"), encoding: .utf8)
        let shelves = try String(contentsOf: sources.appendingPathComponent("ShelvesView.swift"), encoding: .utf8)
        #expect(home.contains("ShelvesFocus.collections.request()"))
        #expect(home.contains("ShelvesFocus.lists.request()"))
        #expect(shelves.contains(".id(ShelvesFocus.collections.sectionID)"))
        #expect(shelves.contains(".id(ShelvesFocus.lists.sectionID)"))
    }
}
