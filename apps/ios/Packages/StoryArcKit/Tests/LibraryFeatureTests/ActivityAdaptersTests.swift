import Foundation
import Testing

@testable import LibraryFeature
import Persistence
import StoryArcCore

/// `background-activity`: the existing runners report into the one model through thin adapters.
/// Case for case with Android's `ActivityAdaptersTest`.
@Suite("Runners become activity jobs")
struct ActivityAdaptersTests {
    private func download(_ id: String, _ state: Download.State, bytes: Int64 = 0, expected: Int64? = nil) -> Download {
        Download(
            id: id, title: id, remote: URL(fileURLWithPath: "/r"), mediaType: "application/zip",
            state: state, expectedBytes: expected, downloadedBytes: bytes
        )
    }

    private func downloads(_ list: [Download]) -> ActivityJob? {
        ActivityAdapters.downloads(list, title: "Downloads") { "\($0) left" }
    }

    @Test("No active download gives no job")
    func none() {
        #expect(downloads([]) == nil)
        #expect(downloads([download("a", .finished)]) == nil)
    }

    @Test("Queued and running downloads are one running job with the count left")
    func running() throws {
        let job = try #require(downloads([download("a", .running), download("b", .queued)]))
        #expect(job.kind == .downloads)
        #expect(job.state == .running)
        #expect(job.step == "2 left")
        #expect(job.progress == .indeterminate)
    }

    @Test("A fraction shows when every active download states its size")
    func fraction() throws {
        let job = try #require(downloads([
            download("a", .running, bytes: 25, expected: 100),
            download("b", .queued, bytes: 0, expected: 100)
        ]))
        #expect(job.progress == .fraction(0.125))
    }

    @Test("Paused downloads are waiting and failed ones are failed")
    func pausedAndFailed() throws {
        #expect(try #require(downloads([download("a", .paused(.byReader))])).state == .waiting)
        #expect(try #require(downloads([download("b", .failed(reason: "No answer", attempts: 3))])).state == .failed)
        let mixed = [download("b", .failed(reason: "x", attempts: 3)), download("c", .running)]
        #expect(try #require(downloads(mixed)).state == .running)
    }

    private func sync(_ status: LibrarySyncRunner.Status) -> ActivityJob? {
        ActivityAdapters.sync(
            status, title: "Library sync", syncing: "Syncing", unreachable: "No answer", refused: "Cannot read"
        )
    }

    @Test("A sync that runs is running and an unreachable place is waiting")
    func syncStates() throws {
        #expect(try #require(sync(.syncing)).state == .running)
        #expect(try #require(sync(.syncing)).step == "Syncing")
        #expect(try #require(sync(.unreachable)).state == .waiting)
        #expect(try #require(sync(.unreachable)).step == "No answer")
    }

    @Test("A sync with nothing to say gives no job")
    func syncQuiet() {
        #expect(sync(.off) == nil)
        #expect(sync(.idle) == nil)
        #expect(sync(.synced(Date())) == nil)
    }

    @Test("A refused place is a failure")
    func refused() throws {
        #expect(try #require(sync(.refused(.notALibraryDocument))).state == .failed)
    }

    @Test("Held positions are one waiting job with the count, and none is no job")
    func heldPositions() throws {
        #expect(ActivityAdapters.pendingPositions(0, title: "Reading positions") { "\($0) waiting" } == nil)
        let job = try #require(ActivityAdapters.pendingPositions(3, title: "Reading positions") { "\($0) waiting" })
        #expect(job.kind == .pendingPositions)
        #expect(job.state == .waiting)
        #expect(job.step == "3 waiting")
    }
}
