public import Foundation

/// What the reading statistics section states: time read, books finished this year, and the
/// current streak. Worked out on the device from two things it holds: the seconds read on each
/// day, and the moments publications were finished.
///
/// A day is a local calendar day, named by ``dayKey(_:calendar:)``. Android's
/// `ReadingStatistics` mirrors this type case for case.
public struct ReadingStatistics: Sendable, Equatable {
    /// The longest gap between two saved positions that counts as reading. A longer gap is a
    /// break, not a page that took that long.
    public static let creditCap: TimeInterval = 180

    /// How close to now a saved position must be to count as live reading. An import or a
    /// sync writes positions stamped in the past, and they are not reading.
    public static let liveWindow: TimeInterval = 60

    public let totalSeconds: Int
    public let finishedThisYear: Int
    public let currentStreak: Int

    public init(secondsByDay: [String: Int], finishedAt: [Date], now: Date, calendar: Calendar) {
        totalSeconds = secondsByDay.values.reduce(0, +)

        let year = calendar.component(.year, from: now)
        finishedThisYear = finishedAt.filter { calendar.component(.year, from: $0) == year }.count

        // A day with no reading yet today does not break a streak that ran up to yesterday.
        var day = calendar.startOfDay(for: now)
        func read(_ day: Date) -> Bool { (secondsByDay[Self.dayKey(day, calendar: calendar)] ?? 0) > 0 }
        if !read(day), let yesterday = calendar.date(byAdding: .day, value: -1, to: day) { day = yesterday }
        var streak = 0
        while read(day), let before = calendar.date(byAdding: .day, value: -1, to: day) {
            streak += 1
            day = before
        }
        currentStreak = streak
    }

    /// The key a day is stored under: `yyyy-MM-dd` in the calendar's own time zone.
    public static func dayKey(_ date: Date, calendar: Calendar) -> String {
        let parts = calendar.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", parts.year ?? 0, parts.month ?? 0, parts.day ?? 0)
    }

    /// The seconds of reading a saved position stands for: the gap since the one before it,
    /// capped. Zero when the save is not live, or does not come after the previous one.
    public static func credit(from previous: Date, to saved: Date, now: Date) -> Int {
        guard abs(now.timeIntervalSince(saved)) <= liveWindow else { return 0 }
        let gap = saved.timeIntervalSince(previous)
        return gap > 0 ? Int(min(gap, creditCap)) : 0
    }
}
