import Foundation
import Testing

@testable import LibraryFeature

/// `background-activity`, no double-up: while the Library strip already says a source is being
/// read, the indicator on that screen omits the source-read row. Both states are asserted, case
/// for case with Android's `ActivityStripOverlapTest`.
@Suite("The indicator and the Library strip do not say one read twice")
struct ActivityStripOverlapTests {
    private func job(_ id: String, _ kind: ActivityKind, _ state: ActivityState = .running) -> ActivityJob {
        ActivityJob(id: id, kind: kind, title: id, step: nil, progress: .indeterminate, state: state)
    }

    private var jobs: [ActivityJob] {
        [job("source-read-1", .sourceRead), job("source-read-2", .sourceRead, .failed), job("downloads", .downloads)]
    }

    @Test("A strip that speaks of the read drops the running source-read row")
    func dropsTheRunningRead() {
        let notices: [LibraryNotice] = [.stillBeingRead(1), .cached(Date()), .refreshing]
        for notice in notices {
            let ids = ActivityOverlap.without(jobs, notice: notice).map(\.id)
            #expect(ids == ["source-read-2", "downloads"], "\(notice)")
        }
    }

    @Test("A strip with nothing to say about the read keeps every row")
    func keepsEveryRow() {
        let notices: [LibraryNotice?] = [LibraryNotice.none, .checked(Date()), nil]
        for notice in notices {
            #expect(ActivityOverlap.without(jobs, notice: notice) == jobs, "\(String(describing: notice))")
        }
    }

    @Test("A failed read is never stripped, because the strip does not say it failed")
    func keepsTheFailure() {
        let kept = ActivityOverlap.without(jobs, notice: .refreshing)
        #expect(kept.contains { $0.id == "source-read-2" && $0.state == .failed })
    }
}
