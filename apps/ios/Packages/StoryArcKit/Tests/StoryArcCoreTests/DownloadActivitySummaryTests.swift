import Foundation
import Testing

@testable import StoryArcCore

@Suite("Download activity summary")
struct DownloadActivitySummaryTests {
    private func download(
        _ id: String, _ state: Download.State, of expected: Int64? = nil, got: Int64 = 0
    ) -> Download {
        Download(
            id: id, title: id, remote: URL(fileURLWithPath: "/\(id).epub"),
            mediaType: "application/epub+zip", state: state,
            expectedBytes: expected, downloadedBytes: got
        )
    }

    private func summary(_ downloads: Download...) -> DownloadActivitySummary? {
        DownloadActivitySummary(DownloadLibrary(downloads: downloads))
    }

    @Test("An empty queue has no summary, which is what ends the activity")
    func emptyQueue() {
        #expect(summary() == nil)
        #expect(summary(download("a", .finished, of: 10, got: 10)) == nil)
    }

    @Test("Bytes add up across the downloads that state a size")
    func bytesAddUp() throws {
        let result = try #require(summary(
            download("a", .running, of: 100, got: 50),
            download("b", .queued, of: 300, got: 0)
        ))
        #expect(result.titles == 2)
        #expect(result.fraction == 0.125)
        #expect(!result.waiting)
    }

    @Test("A download with no stated size adds nothing to either sum")
    func unsizedAddsNothing() throws {
        let result = try #require(summary(
            download("a", .running, of: 100, got: 50), download("b", .running, got: 900)
        ))
        #expect(result.titles == 2)
        #expect(result.fraction == 0.5)
    }

    @Test("With no size stated anywhere there is no fraction")
    func noSizeNoFraction() throws {
        let result = try #require(summary(download("a", .running, got: 5)))
        #expect(result.fraction == nil)
    }

    @Test("Held by the reader or failed is left out; held by the connection or disk is kept")
    func whatCounts() throws {
        let result = try #require(summary(
            download("a", .paused(.byReader), of: 10),
            download("b", .failed(reason: "x", attempts: 3), of: 10),
            download("c", .paused(.waitingForWiFi), of: 10, got: 5),
            download("d", .paused(.outOfSpace), of: 10)
        ))
        #expect(result.titles == 2)
        #expect(result.waiting)
    }
}
