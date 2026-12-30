internal import Foundation
internal import Persistence
internal import StoryArcCore

/// Thin adapters from the runners that already exist to ``ActivityJob`` values. A runner keeps
/// its own logic and its own state; these only read it. Words come in as arguments because a
/// job is shown in the reader's language. Android's `ActivityAdapters` is the twin.
enum ActivityAdapters {
    static let downloadsID = "downloads"
    static let librarySyncID = "library-sync"
    static let pendingPositionsID = "pending-positions"

    /// Reading positions held for a server that was not there: one grey waiting row, or none.
    static func pendingPositions(_ held: Int, title: String, waiting: (Int) -> String) -> ActivityJob? {
        guard held > 0 else { return nil }
        return ActivityJob(
            id: pendingPositionsID, kind: .pendingPositions, title: title, step: waiting(held),
            progress: .indeterminate, state: .waiting
        )
    }

    /// The download queue as one job, or nil when nothing is queued, paused or failed.
    static func downloads(_ downloads: [Download], title: String, left: (Int) -> String) -> ActivityJob? {
        let active = downloads.filter { $0.state.isActive }
        let paused = downloads.filter { if case .paused = $0.state { true } else { false } }
        let failed = downloads.filter { if case .failed = $0.state { true } else { false } }
        let state: ActivityState
        let shown: [Download]
        if !active.isEmpty {
            (state, shown) = (.running, active)
        } else if !paused.isEmpty {
            (state, shown) = (.waiting, paused)
        } else if !failed.isEmpty {
            (state, shown) = (.failed, failed)
        } else {
            return nil
        }
        let sizes = shown.compactMap { $0.expectedBytes }.filter { $0 > 0 }
        var progress = ActivityProgress.indeterminate
        if state == .running, sizes.count == shown.count {
            let have = shown.reduce(Int64(0)) { $0 + $1.downloadedBytes }
            progress = .fraction(Double(have) / Double(sizes.reduce(0, +)))
        }
        return ActivityJob(
            id: downloadsID, kind: .downloads, title: title, step: left(shown.count), progress: progress, state: state
        )
    }

    /// The library sync as one job. A sync with nothing to say (off, idle, done) is no job.
    static func sync(
        _ status: LibrarySyncRunner.Status, title: String, syncing: String, unreachable: String, refused: String
    ) -> ActivityJob? {
        let state: ActivityState
        let step: String
        switch status {
        case .syncing: (state, step) = (.running, syncing)
        case .unreachable: (state, step) = (.waiting, unreachable)
        case .refused: (state, step) = (.failed, refused)
        case .off, .idle, .synced: return nil
        }
        return ActivityJob(
            id: librarySyncID, kind: .librarySync, title: title, step: step, progress: .indeterminate, state: state
        )
    }
}
