import Foundation

internal import StoryArcCore

/// When a server read that failed is asked again.
///
/// A first read that stalls once used to be final: the source kept saying "connecting" and
/// nothing asked it again until the network changed or the app came back to the foreground. A
/// read that failed for a reason a second try can cure (``SourceReadFailure/retries``) now
/// waits on the schedule the source probe uses, ``SourceProbe/delay(afterFailures:)``, and
/// reads again. Android's `ReadRetry` is the same rule.
///
/// Bounded, unlike the probe loop: a probe is a cheap question and a read is the whole
/// library. Five tries wait 5, 10, 20, 40 and 80 seconds; then the reader's own Try again, or
/// the next trigger, is what asks.
enum ReadRetry {
    static let attempts = 5

    /// The waiting retries of the library's last failed read. One library model runs in the
    /// app, so one slot is enough; the next read replaces it.
    @MainActor static var waiting: Task<Void, Never>?

    /// Waits, then calls `read`, until it answers that nothing is left to retry, the attempts
    /// are used, or the task is cancelled. `wait` is a parameter so a test runs it without a
    /// clock.
    nonisolated(nonsending) static func whileFailing(
        wait: (TimeInterval) async -> Void = { try? await Task.sleep(for: .seconds($0)) },
        read: () async -> Bool
    ) async {
        for failure in 1...attempts {
            await wait(SourceProbe.delay(afterFailures: failure))
            if Task.isCancelled { return }
            if await !read() { return }
        }
    }
}

extension LibraryModel {
    /// Every configured server's publications, adopted as a scanned file is, and asked again
    /// on the backoff schedule while a source failed for a reason a retry can cure.
    public func readServers() async {
        ReadRetry.waiting?.cancel()
        guard await readServersOnce() else { return }
        ReadRetry.waiting = Task { await ReadRetry.whileFailing { await self.readServersOnce() } }
    }
}
