public import Foundation

public import StoryArcCore

/// The seconds read on each day, kept only on this device.
///
/// Not part of `ReadingProgress` and not in a library export: it is a record of when the
/// reader read, which no source and no other device needs. Clearing reading history clears it.
///
/// `@unchecked Sendable` for the reason ``KavitaProgressStore`` gives. Android's
/// `ReadingTimeStore` mirrors it.
public struct ReadingTimeStore: @unchecked Sendable {
    private let defaults: UserDefaults
    private let key = "app.storyarc.reading.secondsByDay"

    public init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    /// Seconds read, keyed by ``ReadingStatistics/dayKey(_:calendar:)``.
    public func secondsByDay() -> [String: Int] {
        defaults.dictionary(forKey: key) as? [String: Int] ?? [:]
    }

    /// Adds seconds to the day of `date`. Zero or less changes nothing.
    public func add(_ seconds: Int, on date: Date, calendar: Calendar = .current) {
        guard seconds > 0 else { return }
        var days = secondsByDay()
        days[ReadingStatistics.dayKey(date, calendar: calendar), default: 0] += seconds
        defaults.set(days, forKey: key)
    }

    public func clear() {
        defaults.removeObject(forKey: key)
    }
}
