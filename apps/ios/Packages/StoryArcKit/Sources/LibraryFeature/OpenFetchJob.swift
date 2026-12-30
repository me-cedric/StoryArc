internal import Foundation

/// A comic or book fetched for the reader to open, as a job on the indicator: named for the
/// publication, with the bytes received as a percentage when the server states a size. It leaves
/// the list when the reader opens it or the fetch fails. Android's `OpenFetchJob` is the twin.
@MainActor
enum OpenFetchJob {
    static func id(_ chapterID: Int) -> String { "open-fetch-\(chapterID)" }

    static func start(_ activity: ActivityJobs?, chapterID: Int, title: String) {
        let step = String(localized: "activity.opening", bundle: .module.inChosenLanguage, locale: .storyArc)
        activity?.start(ActivityJob(
            id: id(chapterID), kind: .openFetch, title: title, step: step, progress: .indeterminate, state: .running
        ))
    }

    static func progress(_ activity: ActivityJobs?, chapterID: Int, _ received: Int64, _ total: Int64) {
        let shown: ActivityProgress = total > 0 ? .fraction(Double(received) / Double(total)) : .indeterminate
        activity?.update(id(chapterID), progress: shown)
    }

    static func end(_ activity: ActivityJobs?, chapterID: Int) {
        activity?.finish(id(chapterID))
    }
}
