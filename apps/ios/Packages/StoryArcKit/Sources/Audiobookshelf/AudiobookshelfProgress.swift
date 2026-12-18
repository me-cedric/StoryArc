public import Foundation

public import StoryArcCore

/// The two-way translation between a `ReadingPosition.listening` and the server's one number:
/// seconds from the start of the book. Pure. Android's `AudiobookshelfProgress` mirrors it.
public enum AudiobookshelfProgress {

    /// Seconds from the start of the book, given the length of each part in seconds.
    public static func seconds(part: Int, offset: TimeInterval, partSeconds: [Double]) -> Double {
        partSeconds.prefix(min(max(part, 0), partSeconds.count)).reduce(0, +) + offset
    }

    /// The part and the offset that hold `seconds`. Past the end clamps to the end of the last part.
    public static func position(seconds: Double, partSeconds: [Double]) -> ReadingPosition {
        let count = partSeconds.count
        var left = max(0, seconds)
        for (index, length) in partSeconds.enumerated() {
            if left < length || index == count - 1 {
                return .listening(part: index, partCount: count, offset: min(left, length), of: length)
            }
            left -= length
        }
        return .listening(part: 0, partCount: 0, offset: 0, of: nil)
    }

    /// ADR-0006's table, applied to what the server said. The remote record wears the local
    /// identity. A server record has a finished flag, so it is carried.
    public static func merge(
        _ remote: AbsProgress, into local: ReadingProgress, partSeconds: [Double]
    ) -> ProgressMergeOutcome {
        guard case .listening = local.position else { return .keepLocalAndPush(local) }
        var said = local
        said.position = position(seconds: remote.currentTime, partSeconds: partSeconds)
        said.isFinished = remote.isFinished
        said.finishedAt = remote.isFinished ? Date(timeIntervalSince1970: Double(remote.lastUpdate) / 1000) : nil
        return ProgressMerge.merge(local: local, remote: said)
    }
}
