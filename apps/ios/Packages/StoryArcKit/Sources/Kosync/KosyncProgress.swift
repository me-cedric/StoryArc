public import Foundation

public import StoryArcCore

/// What a kosync server holds for one book.
public struct KosyncRemote: Sendable, Equatable {
    public let document: String
    public let progress: String
    public let percentage: Double
    public let device: String
    public let deviceID: String

    public init(document: String, progress: String, percentage: Double, device: String, deviceID: String) {
        self.document = document
        self.progress = progress
        self.percentage = percentage
        self.device = device
        self.deviceID = deviceID
    }

    /// A record, or nil for an answer with no percentage. The server answers a book it has
    /// never seen with an empty object, so a missing field means "no record", not an error.
    public static func parse(_ body: Data) -> KosyncRemote? {
        guard let json = try? JSONSerialization.jsonObject(with: body) as? [String: Any],
              let percentage = (json["percentage"] as? NSNumber)?.doubleValue
        else { return nil }
        return KosyncRemote(
            document: json["document"] as? String ?? "",
            progress: json["progress"] as? String ?? "",
            percentage: percentage,
            device: json["device"] as? String ?? "",
            deviceID: json["device_id"] as? String ?? ""
        )
    }
}

/// The two-way translation between a ``ReadingPosition`` and KOReader's progress string and
/// percentage. Pure. Android's `KosyncProgress` mirrors it.
public enum KosyncProgress {

    /// The progress string KOReader reads back, or nil for a position kosync cannot hold.
    ///
    /// A page counts from one. A reflowable position names the chapter's document fragment,
    /// which KOReader opens at the start of that chapter. shortcut: exact to the chapter, not
    /// to the paragraph; upgrade with an xpointer conversion when a reader asks.
    public static func progress(for position: ReadingPosition, fragment: Int = 1) -> String? {
        switch position {
        case let .page(index, _): String(index + 1)
        case .reflowable: "/body/DocFragment[\(max(1, fragment))]/body"
        case .listening: nil
        }
    }

    /// The server's place as a position of the same kind as `local`.
    ///
    /// A page number is trusted when it fits the book. Anything else (an xpointer, a number
    /// past the end) falls back to the percentage, which every KOReader format sends.
    public static func position(from remote: KosyncRemote, like local: ReadingPosition) -> ReadingPosition {
        let fraction = min(1, max(0, remote.percentage))
        switch local {
        case let .page(_, total):
            if let page = Int(remote.progress), (1...max(1, total)).contains(page) {
                return .page(index: page - 1, of: total)
            }
            return .page(index: Int((fraction * Double(max(0, total - 1))).rounded()), of: total)
        case let .reflowable(_, locator, _):
            return .reflowable(progression: fraction, locator: locator)
        case .listening:
            return local
        }
    }

    /// ADR-0006's table, applied to what the server said. The remote record wears the local
    /// identity, and is never finished: a server cannot unfinish a book, and kosync has no
    /// finished flag to set.
    public static func merge(_ remote: KosyncRemote, into local: ReadingProgress) -> ProgressMergeOutcome {
        var said = local
        said.position = position(from: remote, like: local.position)
        said.isFinished = false
        said.finishedAt = nil
        return ProgressMerge.merge(local: local, remote: said)
    }
}
