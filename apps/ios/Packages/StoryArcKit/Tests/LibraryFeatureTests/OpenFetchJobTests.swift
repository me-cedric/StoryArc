import Foundation
import Testing

@testable import LibraryFeature

/// `background-activity`: a publication fetched to be opened is a job that leaves when it ends.
/// Case for case with Android's `OpenFetchJobTest`.
@Suite("A chapter fetched to be opened is a job")
@MainActor
struct OpenFetchJobTests {
    private let ledger = ActivityJobs()

    @Test("A fetch is a running job that leads the list")
    func leads() throws {
        OpenFetchJob.start(ledger, chapterID: 7, title: "Issue 3")
        let job = try #require(ledger.jobs.first)
        #expect(job.kind == .openFetch)
        #expect(job.state == .running)
        #expect(ActivityJobs.lead(of: ledger.jobs) == job)
    }

    @Test("Received bytes become a percentage when the size is stated")
    func percentage() {
        OpenFetchJob.start(ledger, chapterID: 7, title: "Issue 3")
        OpenFetchJob.progress(ledger, chapterID: 7, 50, 200)
        #expect(ledger.jobs.first?.progress.percent == 25)
        OpenFetchJob.progress(ledger, chapterID: 7, 80, -1)
        #expect(ledger.jobs.first?.progress.percent == nil)
    }

    @Test("Ending the fetch removes the row, opened or failed")
    func ends() {
        OpenFetchJob.start(ledger, chapterID: 7, title: "Issue 3")
        OpenFetchJob.end(ledger, chapterID: 7)
        #expect(ledger.jobs.isEmpty)
    }

    @Test("The opening reports its fetch and ends it on both paths")
    func wired() {
        let code = LibraryFeatureSource.code(of: "Sources/LibraryFeature/KavitaEntryOpening.swift")
        #expect(code.contains("OpenFetchJob.start("))
        #expect(code.contains("OpenFetchJob.progress("))
        #expect(code.components(separatedBy: "OpenFetchJob.end(").count - 1 == 2)
    }

    @Test("The reader's next-entry fetch reports into the same ledger")
    func nextEntryReports() {
        let code = LibraryFeatureSource.code(of: "Sources/LibraryFeature/ServerListContext.swift")
        #expect(code.contains("activity: model?.activity"))
        #expect(code.contains("through: client, reportingTo: model"))
        let app = LibraryFeatureSource.code(of: "../../App/NextEntryOpening.swift")
        #expect(app.contains("reportingTo: library"))
    }
}
