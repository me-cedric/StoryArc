import Foundation
@testable import LibraryFeature
import Persistence
import StoryArcCore
import Testing

/// `source-lifecycle`: a series the first page could not read is written down, the activity
/// list says how many were skipped, and its Try again reads only those. Twin of Android's
/// `SkippedSeriesTest`.
@MainActor
@Suite("Series the first page skipped")
struct SkippedSeriesTests {
    private let sourceID = UUID()
    private let store = KavitaFailedSeriesStore()

    private func model() -> LibraryModel {
        let model = LibraryModel()
        model.registry = SourceRegistry(
            sources: [Source(id: sourceID, displayName: "Attic", kind: .kavitaServer)]
        )
        return model
    }

    @Test("Series the first page skipped are written down and shown as a row")
    func recorded() throws {
        defer { store.record([], for: sourceID) }
        let model = model()
        var reading = ServerLibrary.Reading()
        reading.skipped[sourceID] = [5, 9]

        model.adoptPartialSources(reading)

        #expect(store.pending(for: sourceID) == [5, 9])
        let row = try #require(model.activity.jobs.first { $0.id == SkippedSeries.jobID(sourceID) })
        #expect(row.state == .failed)
        #expect(row.title == "Attic")
        #expect(row.retryable)
    }

    @Test("The row leaves when no series are left to read")
    func leaves() {
        defer { store.record([], for: sourceID) }
        let model = model()
        model.noteSkippedSeries([sourceID: [5]])

        model.reportSkippedSeries(sourceID, left: 0)

        #expect(!model.activity.jobs.contains { $0.id == SkippedSeries.jobID(sourceID) })
    }

    @Test("Only a skipped-series row retries series instead of the whole read")
    func routing() {
        #expect(SkippedSeries.source(of: SkippedSeries.jobID(sourceID)) == sourceID)
        #expect(SkippedSeries.source(of: "source-read-\(sourceID.uuidString)") == nil)
    }

    @Test("The first page hands its skipped series to the read")
    func wired() {
        let code = LibraryFeatureSource.code(of: "Sources/LibraryFeature/ServerLibrary.swift")
        #expect(code.contains("reading.noteSkipped(fetched.failedSeriesIDs, of: source.id)"))
        #expect(code.contains("noteSkippedSeries(reading.skipped)"))
    }
}
