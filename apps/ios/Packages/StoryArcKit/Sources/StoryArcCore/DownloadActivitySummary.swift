public import Foundation

/// What the download queue shows outside the app, and nothing more.
///
/// `offline-downloads`, *Progress outside the app*. Pure, so the rule is the same on the lock
/// screen as in a test. A download is counted when it is running, queued, or held only because
/// the connection or the disk does not allow it. One the reader paused, one that failed and one
/// that finished are not: the first two wait for a person, the last is done.
public struct DownloadActivitySummary: Codable, Hashable, Sendable {
    /// How many downloads are counted.
    public let titles: Int

    /// Bytes arrived over bytes stated, for the downloads that state a size. `nil` when none
    /// does, so a bar is drawn without a fill level rather than at a number nobody gave.
    public let fraction: Double?

    /// True when none of the counted downloads is moving bytes.
    public let waiting: Bool

    /// `nil` when nothing is counted: the activity ends with the queue.
    public init?(_ library: DownloadLibrary) {
        let counted = library.pending.filter {
            switch $0.state {
            case .running, .queued, .paused(.waitingForWiFi), .paused(.outOfSpace): true
            case .paused(.byReader), .failed, .finished: false
            }
        }
        guard !counted.isEmpty else { return nil }
        titles = counted.count
        waiting = !counted.contains { $0.state == .running }
        let sized = counted.filter { ($0.expectedBytes ?? 0) > 0 }
        let total = sized.reduce(Int64(0)) { $0 + ($1.expectedBytes ?? 0) }
        let got = sized.reduce(Int64(0)) { $0 + $1.downloadedBytes }
        fraction = total > 0 ? min(1, Double(got) / Double(total)) : nil
    }
}
