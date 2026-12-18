public import Foundation

/// A recap of a book so far, as shown.
public struct Recap: Sendable, Equatable, Codable {
    public let text: String
    /// Whether it covers only the most recent part of the text.
    public let isPartial: Bool

    public init(text: String, isPartial: Bool) {
        self.text = text
        self.isPartial = isPartial
    }
}

/// The last recap made for each book, kept only on this device.
///
/// One recap for each book, valid at the position it was made for, to the percent. Not in a
/// library export and not synced. Clearing reading history clears it.
///
/// `@unchecked Sendable` for the reason ``ReadingTimeStore`` gives.
public struct RecapStore: @unchecked Sendable {
    private struct Entry: Codable {
        let percent: Int
        let recap: Recap
    }

    private let defaults: UserDefaults
    private let key = "app.storyarc.recaps"

    public init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    private func entries() -> [String: Entry] {
        defaults.data(forKey: key).flatMap { try? JSONDecoder().decode([String: Entry].self, from: $0) } ?? [:]
    }

    private static func percent(_ fraction: Double) -> Int { Int((fraction * 100).rounded(.down)) }

    /// The recap made at this position, or nil.
    public func recap(for id: String, at fraction: Double) -> Recap? {
        entries()[id].flatMap { $0.percent == Self.percent(fraction) ? $0.recap : nil }
    }

    /// Keeps a recap, replacing the book's earlier one.
    public func save(_ recap: Recap, for id: String, at fraction: Double) {
        var all = entries()
        all[id] = Entry(percent: Self.percent(fraction), recap: recap)
        defaults.set(try? JSONEncoder().encode(all), forKey: key)
    }

    public func clear() {
        defaults.removeObject(forKey: key)
    }
}
