import Foundation
import StoryArcCore
import Testing

@testable import Persistence

/// `reading-progress`, *Reading statistics*: the time between live saves is credited to the
/// day, and clearing history clears it. Android's `ReadingTimeTest` asserts the same cases.
@Suite("Reading time")
struct ReadingTimeTests {
    private let identity = PublicationIdentity(normalizedPath: "/comics/bone.cbz")
    private var utc: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone.gmt
        return calendar
    }

    private func fixture() throws -> (ProgressStore, ReadingTimeStore) {
        let defaults = try #require(UserDefaults(suiteName: "reading-time-\(UUID().uuidString)"))
        let time = ReadingTimeStore(defaults: defaults)
        return (try ProgressStore.inMemory(readingTime: time), time)
    }

    private func page(_ index: Int, at moment: Date) -> ReadingProgress {
        ReadingProgress(identity: identity, position: .page(index: index, of: 20), updatedAt: moment)
    }

    private func total(_ time: ReadingTimeStore) -> Int { time.secondsByDay().values.reduce(0, +) }

    @Test("The gap between two live saves is credited")
    func creditsTheGap() async throws {
        let (store, time) = try fixture()
        let now = Date()
        try await store.save(page(1, at: now.addingTimeInterval(-30)))
        try await store.save(page(2, at: now))
        #expect(total(time) == 30)
    }

    @Test("The first save of a publication credits nothing")
    func firstSaveCreditsNothing() async throws {
        let (store, time) = try fixture()
        try await store.save(page(1, at: Date()))
        #expect(total(time) == 0)
    }

    @Test("A save stamped in the past, as an import writes, credits nothing")
    func pastSaveCreditsNothing() async throws {
        let (store, time) = try fixture()
        let old = Date().addingTimeInterval(-86_400)
        try await store.save(page(1, at: old.addingTimeInterval(-30)))
        try await store.save(page(2, at: old))
        #expect(total(time) == 0)
    }

    @Test("Clearing history clears the time read")
    func clearing() async throws {
        let (store, time) = try fixture()
        let now = Date()
        try await store.save(page(1, at: now.addingTimeInterval(-30)))
        try await store.save(page(2, at: now))
        try await store.clear()
        #expect(time.secondsByDay().isEmpty)
    }

    @Test("Seconds add up within one day, and zero adds nothing")
    func adding() throws {
        let defaults = try #require(UserDefaults(suiteName: "reading-time-\(UUID().uuidString)"))
        let time = ReadingTimeStore(defaults: defaults)
        let moment = Date(timeIntervalSince1970: 1_781_524_800)
        time.add(20, on: moment, calendar: utc)
        time.add(40, on: moment, calendar: utc)
        time.add(0, on: moment, calendar: utc)
        #expect(time.secondsByDay() == ["2026-06-15": 60])
    }
}
