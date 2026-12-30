internal import Foundation
internal import Observation

/// What kind of work a job is. The declaration order is the order they lead in (design D2).
enum ActivityKind: Int, CaseIterable, Sendable { case openFetch, sourceRead, librarySync, downloads, pendingPositions }

enum ActivityState: Sendable { case running, waiting, failed, done }

/// How far along a job is, when it can say.
enum ActivityProgress: Equatable, Sendable {
    case indeterminate
    case fraction(Double)
    case count(done: Int, of: Int)

    /// The percentage this shows, or nil when the job cannot say how far along it is.
    var percent: Int? {
        switch self {
        case .indeterminate: nil
        case .fraction(let value): Int(min(max(value, 0), 1) * 100)
        case .count(let done, let total): total <= 0 ? 0 : Int(Double(min(max(done, 0), total)) * 100 / Double(total))
        }
    }
}

/// One piece of background work. `title` and `step` are already in the reader's language.
struct ActivityJob: Identifiable, Equatable, Sendable {
    let id: String
    var kind: ActivityKind
    var title: String
    var step: String?
    var progress: ActivityProgress
    var state: ActivityState
    /// A failed job the reader can ask to run again. A refused key is not one: asking cannot change it.
    var retryable = false
}

/// What the indicator says: the lead job, and how many others run beside it.
struct ActivityLine: Equatable, Sendable {
    let job: ActivityJob
    let more: Int
    var waiting: Bool { job.state == .waiting }
    var failed: Bool { job.state == .failed }
}

/// The one place text enters a job. A job is shown on every main page, so it holds no secret.
enum ActivityText {
    static func safe(_ text: String) -> String {
        var result = text
        for pattern in [#"https?://\S+"#, #"\b(?:api[_-]?key|token|password)=\S+"#] {
            result = result.replacingOccurrences(of: pattern, with: "", options: [.regularExpression, .caseInsensitive])
        }
        return result.replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
    }
}

/// Every job the app is running, joined (`background-activity`). It does not own the work: each
/// runner reports into it through `start`, `update`, `finish` and `fail`, and the ranking
/// decides what the one line says.
@MainActor
@Observable
final class ActivityJobs {
    private(set) var jobs: [ActivityJob] = []

    func start(_ job: ActivityJob) {
        var safe = job
        safe.title = ActivityText.safe(job.title)
        safe.step = job.step.map(ActivityText.safe)
        jobs.removeAll { $0.id == job.id }
        jobs.append(safe)
    }

    func update(_ id: String, step: String? = nil, progress: ActivityProgress? = nil, state: ActivityState? = nil) {
        guard let index = jobs.firstIndex(where: { $0.id == id }) else { return }
        if let step { jobs[index].step = ActivityText.safe(step) }
        if let progress { jobs[index].progress = progress }
        if let state { jobs[index].state = state }
    }

    /// A finished job leaves.
    func finish(_ id: String) { jobs.removeAll { $0.id == id } }

    /// A failed job stays until the reader dismisses it or it is started again.
    func fail(_ id: String, reason: String, retryable: Bool = false) {
        update(id, step: reason, state: .failed)
        if let index = jobs.firstIndex(where: { $0.id == id }) { jobs[index].retryable = retryable }
    }

    func dismiss(_ id: String) { finish(id) }

    /// The job the line leads with. A failure leads only when nothing runs; a waiting job
    /// leads last. Within a state the kinds lead in their declared order.
    nonisolated static func lead(of jobs: [ActivityJob]) -> ActivityJob? {
        for state in [ActivityState.running, .failed, .waiting] {
            let match = jobs.filter { $0.state == state }.min { $0.kind.rawValue < $1.kind.rawValue }
            if let match { return match }
        }
        return nil
    }

    nonisolated static func line(of jobs: [ActivityJob]) -> ActivityLine? {
        guard let lead = lead(of: jobs) else { return nil }
        let others = jobs.filter { $0.id != lead.id && $0.state != .done && $0.state != .failed }.count
        return ActivityLine(job: lead, more: others)
    }
}
