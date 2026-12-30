import Foundation
import Testing

@testable import LibraryFeature
import Persistence
import StoryArcCore

/// `background-activity`: the main pages show the ledger, the sync and the downloads as one list,
/// and the indicator is mounted on Home and on the shelf.
@Suite("The activity indicator")
@MainActor
struct ActivityIndicatorTests {
    private func read(_ id: String) -> ActivityJob {
        ActivityJob(
            id: id, kind: .sourceRead, title: "Kavita", step: "Reading", progress: .indeterminate, state: .running
        )
    }

    @Test("The feed joins the ledger, a syncing library and a queued download")
    func joins() {
        let queued = Download(
            id: "a", title: "a", remote: URL(fileURLWithPath: "/r"), mediaType: "application/zip", state: .queued
        )
        let jobs = ActivityFeed.jobs(ledger: [read("source-read-1")], sync: .syncing, downloads: [queued])
        #expect(Set(jobs.map(\.kind)) == [.sourceRead, .librarySync, .downloads])
    }

    @Test("A quiet app has no job, so no toolbar item")
    func quiet() {
        let jobs = ActivityFeed.jobs(ledger: [], sync: .idle, downloads: [])
        #expect(jobs.isEmpty)
        #expect(ActivityJobs.line(of: jobs) == nil)
    }

    @Test("Home and the shelf mount the indicator")
    func mounted() {
        for file in ["HomeScreen.swift", "LibraryView.swift"] {
            let code = LibraryFeatureSource.code(of: "Sources/LibraryFeature/\(file)")
            #expect(code.contains("ActivityToolbarItem(model: model"), "\(file)")
        }
    }
}
