internal import Foundation
internal import StoryArcCore

/// Why a source could not be read, from a closed set. A server that does not answer is retried by
/// the schedule; one that refuses the key is not, because asking again cannot change the answer.
/// Android's `SourceReadFailure` is the twin.
enum SourceReadFailure: Sendable, Equatable, CaseIterable {
    case unreachable
    case refused
    case unreadable

    init(_ error: any Error) {
        switch EntryFailure(error) {
        case .unreachable: self = .unreachable
        case .refused: self = .refused
        default: self = .unreadable
        }
    }

    var retries: Bool { self != .refused }

    var message: String {
        let key: String.LocalizationValue = switch self {
        case .unreachable: "activity.read.unreachable"
        case .refused: "activity.read.refused"
        case .unreadable: "activity.read.unreadable"
        }
        return String(localized: key, bundle: .module.inChosenLanguage, locale: .storyArc)
    }
}

/// One server's read as a job on the indicator, from the first request to the answer.
enum SourceReadJob {
    static func id(_ source: Source) -> String { "source-read-\(source.id)" }

    @MainActor
    static func start(_ source: Source, in activity: ActivityJobs?) {
        guard source.kind != .localFolder else { return }
        let reading = String(localized: "activity.reading", bundle: .module.inChosenLanguage, locale: .storyArc)
        activity?.start(ActivityJob(
            id: id(source), kind: .sourceRead, title: source.displayName,
            step: reading,
            progress: .indeterminate, state: .running
        ))
    }

    @MainActor
    static func end(_ source: Source, failure: SourceReadFailure?, in activity: ActivityJobs?) {
        guard source.kind != .localFolder else { return }
        if let failure {
            activity?.fail(id(source), reason: failure.message, retryable: failure.retries)
        } else {
            activity?.finish(id(source))
        }
    }
}
