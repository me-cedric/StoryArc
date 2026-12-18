import ActivityKit
import Foundation
import Observation

import LibraryFeature
import StoryArcCore

/// Keeps one Live Activity in step with the download queue.
///
/// `offline-downloads`, *Progress outside the app*. It starts when the queue has something to
/// show, updates as bytes arrive and ends when the queue is empty. Everything is local: no
/// push token, no network. A reader who turned Live Activities off gets nothing and loses
/// nothing, because the downloads never depend on it.
///
/// iOS refuses to start an activity from the background, so a queue first filled from a
/// background wake-up has none until the app is next in front. The downloads still run.
@MainActor
final class DownloadActivityController {
    static let shared = DownloadActivityController()

    private let host = Host()
    private var shown: Shown?

    /// What was last sent, with the fraction in whole percent: the queue changes on every
    /// packet, and an activity has an update budget.
    private struct Shown: Equatable {
        let titles: Int
        let percent: Int?
        let waiting: Bool

        init(_ summary: DownloadActivitySummary) {
            titles = summary.titles
            percent = summary.fraction.map { Int($0 * 100) }
            waiting = summary.waiting
        }
    }

    /// Reads the queue now and again after every change to it.
    func follow(_ queue: DownloadQueue) {
        let summary = DownloadActivitySummary(queue.library)
        withObservationTracking {
            _ = queue.library
        } onChange: { [weak self] in
            Task { @MainActor in self?.follow(queue) }
        }
        let next = summary.map(Shown.init)
        guard next != shown else { return }
        shown = next
        Task { [host] in await host.show(summary) }
    }

    /// Serialises the calls. It holds no activity: the system lists the running one, which
    /// also adopts one that survived a relaunch, and a value fetched here stays here.
    private actor Host {
        func show(_ summary: DownloadActivitySummary?) async {
            let current = Activity<DownloadActivityAttributes>.activities.first
            guard let summary else {
                await current?.end(nil, dismissalPolicy: .immediate)
                return
            }
            let content = ActivityContent(state: summary, staleDate: nil)
            if let current {
                await current.update(content)
            } else if ActivityAuthorizationInfo().areActivitiesEnabled {
                _ = try? Activity.request(attributes: DownloadActivityAttributes(), content: content)
            }
        }
    }
}
