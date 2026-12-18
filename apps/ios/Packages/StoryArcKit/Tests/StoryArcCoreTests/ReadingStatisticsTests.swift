import Foundation
import Testing

@testable import StoryArcCore

/// `reading-progress`, *Reading statistics*. Android's `ReadingStatisticsTest` asserts the
/// same table.
@Suite("Reading statistics")
struct ReadingStatisticsTests {
    private var utc: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone.gmt
        return calendar
    }

    /// 2026-06-15 12:00 UTC, a Monday.
    private let now = Date(timeIntervalSince1970: 1_781_524_800)

    private func day(_ offset: Int) -> Date { now.addingTimeInterval(Double(offset) * 86_400) }

    private func key(_ offset: Int) -> String { ReadingStatistics.dayKey(day(offset), calendar: utc) }

    private func stats(
        _ days: [Int: Int] = [:], finished: [Date] = []
    ) -> ReadingStatistics {
        ReadingStatistics(
            secondsByDay: Dictionary(uniqueKeysWithValues: days.map { (key($0.key), $0.value) }),
            finishedAt: finished, now: now, calendar: utc
        )
    }

    @Test("A day is named year, month and day")
    func dayKey() {
        #expect(key(0) == "2026-06-15")
    }

    @Test("Nothing read gives zeroes")
    func empty() {
        #expect(stats() == stats([:], finished: []))
        #expect(stats().totalSeconds == 0)
        #expect(stats().currentStreak == 0)
        #expect(stats().finishedThisYear == 0)
    }

    @Test("Time read is the sum of every day")
    func total() {
        #expect(stats([0: 600, -3: 1_200, -400: 60]).totalSeconds == 1_860)
    }

    @Test("Books finished counts this year only")
    func finishedThisYear() {
        let lastYear = day(-200)
        #expect(stats(finished: [day(-1), day(-30), lastYear]).finishedThisYear == 2)
    }

    @Test("A streak counts the days in a row up to today")
    func streakIncludingToday() {
        #expect(stats([0: 30, -1: 30, -2: 30, -4: 30]).currentStreak == 3)
    }

    @Test("A day not yet read does not break a streak that ran to yesterday")
    func streakThroughYesterday() {
        #expect(stats([-1: 30, -2: 30]).currentStreak == 2)
    }

    @Test("A missed day ends the streak")
    func streakBroken() {
        #expect(stats([-2: 30, -3: 30]).currentStreak == 0)
    }

    @Test("A day with no seconds is not a day read")
    func zeroSecondsIsNotReading() {
        #expect(stats([0: 0, -1: 30]).currentStreak == 1)
    }

    @Test("A gap between saves counts as reading, up to the cap")
    func credit() {
        let saved = now
        #expect(ReadingStatistics.credit(from: saved.addingTimeInterval(-20), to: saved, now: now) == 20)
        #expect(ReadingStatistics.credit(from: saved.addingTimeInterval(-900), to: saved, now: now) == 180)
    }

    @Test("No credit for a save that is not after the last, or not live")
    func noCredit() {
        #expect(ReadingStatistics.credit(from: now, to: now, now: now) == 0)
        #expect(ReadingStatistics.credit(from: now.addingTimeInterval(5), to: now, now: now) == 0)
        let old = now.addingTimeInterval(-3_600)
        #expect(ReadingStatistics.credit(from: old.addingTimeInterval(-20), to: old, now: now) == 0)
    }
}
