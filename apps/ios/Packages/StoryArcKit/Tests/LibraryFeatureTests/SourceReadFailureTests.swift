import Foundation
import Testing

@testable import LibraryFeature
import Kavita
import Persistence
import StoryArcCore

/// `background-activity` D4: a server's read is a job the reader can see, and a failure is named.
/// Case for case with Android's `SourceReadFailureTest`.
@Suite("A source read reports and names its failure")
@MainActor
struct SourceReadFailureTests {
    private func kavita() -> Source {
        Source(displayName: "Home Kavita", kind: .kavitaServer)
    }

    @Test("A server that does not answer is unreachable and is retried")
    func unreachable() {
        #expect(SourceReadFailure(URLError(.cannotFindHost)) == .unreachable)
        #expect(SourceReadFailure(URLError(.timedOut)) == .unreachable)
        #expect(SourceReadFailure(KavitaError.http(status: 503)) == .unreachable)
        #expect(SourceReadFailure.unreachable.retries)
    }

    @Test("A rejected key is refused and is not retried")
    func refused() {
        #expect(SourceReadFailure(KavitaError.keyRejected) == .refused)
        #expect(SourceReadFailure(KavitaError.http(status: 401)) == .refused)
        #expect(!SourceReadFailure.refused.retries)
    }

    @Test("Anything else is unreadable")
    func unreadable() {
        #expect(SourceReadFailure(CocoaError(.fileReadCorruptFile)) == .unreadable)
    }

    @Test("A read is one running job, and finishing removes it")
    func finishes() {
        let activity = ActivityJobs()
        let source = kavita()
        SourceReadJob.start(source, in: activity)
        #expect(activity.jobs.map(\.state) == [.running])
        #expect(activity.jobs.first?.kind == .sourceRead)
        SourceReadJob.end(source, failure: nil, in: activity)
        #expect(activity.jobs.isEmpty)
    }

    @Test("A failed read stays, named, and can be retried unless the key was refused")
    func fails() {
        let activity = ActivityJobs()
        let source = kavita()
        SourceReadJob.start(source, in: activity)
        SourceReadJob.end(source, failure: .unreachable, in: activity)
        #expect(activity.jobs.first?.state == .failed)
        #expect(activity.jobs.first?.retryable == true)
        SourceReadJob.start(source, in: activity)
        SourceReadJob.end(source, failure: .refused, in: activity)
        #expect(activity.jobs.first?.retryable == false)
    }

    @Test("The read starts, finishes and records a failure for each source")
    func wired() {
        let code = LibraryFeatureSource.code(of: "Sources/LibraryFeature/ServerLibrary.swift")
        #expect(code.contains("SourceReadJob.start("))
        #expect(code.contains("SourceReadJob.end("))
        #expect(code.contains("reading.failed[source.id]"))
    }
}
