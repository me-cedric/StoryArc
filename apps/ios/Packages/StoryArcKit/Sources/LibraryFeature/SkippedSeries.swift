import Foundation

internal import Persistence
internal import StoryArcCore

/// The series of a Kavita server that could not be read, and the row that says so.
///
/// A series whose volumes failed twice is skipped, and the page goes on without it. The first
/// page used to drop the id, so the series was lost until a later page happened to hold it
/// again. It is now written to `KavitaFailedSeriesStore`, and the activity list shows a row
/// with how many were skipped. That row's Try again reads only those series, not the library.
/// Android's `SkippedSeries` is the same rule.
enum SkippedSeries {
    private static let prefix = "series-skipped-"

    static func jobID(_ source: UUID) -> String { prefix + source.uuidString }

    /// The source a skipped-series row belongs to, or nil for any other row.
    static func source(of jobID: String) -> UUID? {
        jobID.hasPrefix(prefix) ? UUID(uuidString: String(jobID.dropFirst(prefix.count))) : nil
    }
}

extension ServerLibrary.Reading {
    /// Keeps the series a source's first page could not read; a clean page keeps nothing.
    mutating func noteSkipped(_ ids: [Int], of source: UUID) {
        if !ids.isEmpty { skipped[source] = ids }
    }
}

extension LibraryModel {
    /// Writes a read's skipped series down and shows the row, once for each source.
    func noteSkippedSeries(_ skipped: [UUID: [Int]]) {
        let store = KavitaFailedSeriesStore()
        for (source, ids) in skipped {
            store.record(store.pending(for: source).union(ids), for: source)
            reportSkippedSeries(source, left: store.pending(for: source).count)
        }
    }

    /// The row for `left` skipped series of `source`: shown while any remain, gone when none do.
    func reportSkippedSeries(_ source: UUID, left: Int) {
        let id = SkippedSeries.jobID(source)
        guard left > 0 else { return activity.finish(id) }
        guard let title = registry.sources.first(where: { $0.id == source })?.displayName else { return }
        let step = String(
            localized: "activity.series.skipped \(left)", bundle: .module.inChosenLanguage, locale: .storyArc
        )
        activity.start(
            ActivityJob(
                id: id, kind: .sourceRead, title: title, step: step,
                progress: .indeterminate, state: .failed, retryable: true
            )
        )
    }

    /// Try again from the activity list: a skipped-series row reads those series, any other the servers.
    func retryActivity(_ job: ActivityJob) async {
        if SkippedSeries.source(of: job.id) != nil { retryFailedKavitaSeries() } else { await readServers() }
    }
}
