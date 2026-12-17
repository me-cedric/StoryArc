import Foundation

/// Runs each write after the one before it, so the last one asked for is the last one stored.
@MainActor
final class OrderedWrites {
    private var last: Task<Void, Never>?

    func enqueue(_ write: @escaping @Sendable () async -> Void) {
        let before = last
        last = Task {
            await before?.value
            await write()
        }
    }
}
