public import SwiftUI

internal import DesignSystem
public import Persistence
internal import StoryArcCore

public extension EnvironmentValues {
    /// The library sync the indicator reads. `nil` where the app has none (`background-activity`).
    @Entry var librarySyncRunner: LibrarySyncRunner?
    /// The download queue the indicator reads. `nil` in a screen that has no queue.
    @Entry var activityDownloads: DownloadQueue?
}

extension EnvironmentValues {
    /// Where a screen reports work of its own, such as a chapter fetched to be opened.
    @Entry var activityLedger: ActivityJobs?
}

public extension View {
    /// Lets the screens below report their own work to the library's indicator.
    func activityLedger(of model: LibraryModel) -> some View { environment(\.activityLedger, model.activity) }

    /// Tells the indicator where the sync and the downloads are (`background-activity`).
    func activityFeeds(sync: LibrarySyncRunner?, downloads: DownloadQueue?) -> some View {
        environment(\.librarySyncRunner, sync).environment(\.activityDownloads, downloads)
    }
}

/// The words of a job, chosen now, in the reader's language. Android's strings are the twin.
enum ActivityWords {
    private static func word(_ key: String.LocalizationValue) -> String {
        String(localized: key, bundle: .module.inChosenLanguage, locale: .storyArc)
    }

    static var downloads: String { word("activity.downloads") }
    static var sync: String { word("activity.sync") }
    static var syncing: String { word("activity.syncing") }
    static var unreachable: String { word("activity.sync.unreachable") }
    static var refused: String { word("activity.sync.refused") }
    static func left(_ count: Int) -> String { word("activity.downloads.left \(count)") }
    static var positions: String { word("activity.positions") }
    static func positionsWaiting(_ count: Int) -> String { word("activity.positions.waiting \(count)") }
}

/// Every job the main pages report: the ledger, the sync and the downloads, joined.
enum ActivityFeed {
    @MainActor
    static func jobs(
        ledger: [ActivityJob], sync: LibrarySyncRunner.Status?, downloads: [Download], heldPositions: Int = 0
    ) -> [ActivityJob] {
        var all = ledger
        if let sync, let job = ActivityAdapters.sync(
            sync, title: ActivityWords.sync, syncing: ActivityWords.syncing,
            unreachable: ActivityWords.unreachable, refused: ActivityWords.refused
        ) {
            all.append(job)
        }
        if let job = ActivityAdapters.downloads(downloads, title: ActivityWords.downloads, left: ActivityWords.left) {
            all.append(job)
        }
        if let job = ActivityAdapters.pendingPositions(
            heldPositions, title: ActivityWords.positions, waiting: ActivityWords.positionsWaiting
        ) {
            all.append(job)
        }
        return all
    }
}

/// A trailing toolbar action on Home and the shelves: a ring while something runs, a clock while
/// it waits, a warning when it failed. It is absent while no job exists. The tab bar's bottom
/// accessory is the player's (see `AppShell`), so the indicator is a toolbar item instead.
struct ActivityToolbarItem: ToolbarContent {
    let model: LibraryModel
    /// True while a bulk selection is up: the strip is not drawn then, so nothing is omitted.
    var selecting = false
    @Environment(\.librarySyncRunner) private var runner
    @Environment(\.activityDownloads) private var queue

    var body: some ToolbarContent {
        let jobs = ActivityOverlap.without(
            ActivityFeed.jobs(
                ledger: model.activity.jobs, sync: runner?.status, downloads: queue?.library.downloads ?? [],
                heldPositions: KavitaProgressStore().heldPositions()
            ),
            notice: selecting ? nil : model.stripNotice
        )
        if let line = ActivityJobs.line(of: jobs) {
            ToolbarItem(placement: .primaryAction) {
                ActivityButton(line: line, jobs: jobs, dismiss: model.activity.dismiss) { job in
                    if job.kind == .sourceRead { Task { await model.retryActivity(job) } }
                }
            }
        }
    }
}

struct ActivityButton: View {
    let line: ActivityLine
    let jobs: [ActivityJob]
    let dismiss: (String) -> Void
    let retry: (ActivityJob) -> Void
    @State private var isOpen = false

    var body: some View {
        Button { isOpen = true } label: {
            ActivityGlyph(job: line.job)
        }
        .accessibilityLabel(label)
        .accessibilityIdentifier("activity-action")
        .sheet(isPresented: $isOpen, onDismiss: {
            // A reader who has seen a failure has had it said. It stays only until then.
            for job in jobs where job.state == .failed { dismiss(job.id) }
        }, content: {
            ActivityList(jobs: jobs, retry: retry).presentationDetents([.medium, .large])
        })
    }

    private var label: Text {
        let lead = [line.job.title, line.job.step].compactMap { $0 }.joined(separator: " — ")
        return line.more > 0 ? Text("activity.action.more \(lead) \(line.more)", bundle: .module)
            : Text("activity.action \(lead)", bundle: .module)
    }
}

private struct ActivityGlyph: View {
    let job: ActivityJob

    var body: some View {
        switch job.state {
        case .failed: Image(systemName: "exclamationmark.triangle")
        case .waiting: Image(systemName: "clock")
        default:
            if let percent = job.progress.percent {
                ProgressView(value: Double(percent), total: 100).progressViewStyle(.circular)
            } else {
                ProgressView()
            }
        }
    }
}

/// The sheet: one row for each job, in the order they lead.
struct ActivityList: View {
    let jobs: [ActivityJob]
    var retry: (ActivityJob) -> Void = { _ in }

    var body: some View {
        NavigationStack {
            List(jobs.sorted { $0.kind.rawValue < $1.kind.rawValue }) { job in
                ActivityRow(job: job, retry: retry)
            }
            .navigationTitle(Text("activity.title", bundle: .module))
        }
    }
}

private struct ActivityRow: View {
    let job: ActivityJob
    let retry: (ActivityJob) -> Void
    @Environment(\.theme) private var theme

    var body: some View {
        VStack(alignment: .leading, spacing: StoryArcSpace.xs) {
            Text(job.title)
            if let detail = detail { Text(detail).textRole(.caption).foregroundStyle(.secondary) }
            if job.state == .running, let percent = job.progress.percent {
                ProgressView(value: Double(percent), total: 100)
            }
            if job.state == .failed, job.retryable {
                Button { retry(job) } label: { Text("activity.try.again", bundle: .module) }
                    .foregroundStyle(theme.palette.accentText)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var detail: String? {
        let state: String? = switch job.state {
        case .failed: String(localized: "activity.failed", bundle: .module.inChosenLanguage, locale: .storyArc)
        case .waiting: String(localized: "activity.waiting", bundle: .module.inChosenLanguage, locale: .storyArc)
        default: nil
        }
        let parts = [state, job.step].compactMap { $0 }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }
}
