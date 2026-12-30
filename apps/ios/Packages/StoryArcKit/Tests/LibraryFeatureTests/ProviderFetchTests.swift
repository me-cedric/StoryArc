import Foundation
@testable import LibraryFeature
import StoryArcCore
import Testing

/// `local-library`, *Items that a provider has not downloaded*: opening one asks the provider for
/// the file, shows the wait as a job, and names the reason when the file does not come.
@Suite("A provider's item is fetched before it opens")
struct ProviderFetchTests {

    /// Answers `state(of:)` from a script, and the last answer for ever after.
    private final class Scripted: ProviderFiles, @unchecked Sendable {
        private let lock = NSLock()
        private var script: [ProviderFileState]
        private(set) var started = 0
        let startError: (any Error)?

        init(_ script: [ProviderFileState], startError: (any Error)? = nil) {
            self.script = script
            self.startError = startError
        }

        func state(of url: URL) -> ProviderFileState {
            lock.withLock { script.count > 1 ? script.removeFirst() : (script.first ?? .remote) }
        }

        func startDownload(of url: URL) throws {
            lock.withLock { started += 1 }
            if let startError { throw startError }
        }
    }

    private final class Fractions: @unchecked Sendable {
        private let lock = NSLock()
        private var all: [Double?] = []
        var value: [Double?] { lock.withLock { all } }
        func add(_ fraction: Double?) { lock.withLock { all.append(fraction) } }
    }

    private let url = URL(fileURLWithPath: "/tmp/provider/Issue 1.cbz")
    private let quick = Duration.milliseconds(1)

    @Test("A file already on the device opens at once, with no download asked for")
    func localIsReady() async {
        let provider = Scripted([.local])
        let outcome = await ProviderFetch.materialise(url, provider: provider, poll: quick)
        #expect(outcome == .ready)
        #expect(provider.started == 0)
    }

    @Test("The wait ends when the file arrives, and reports how far it got")
    func arrives() async {
        let provider = Scripted([.remote, .downloading(fraction: 0.25), .downloading(fraction: 0.75), .local])
        let seen = Fractions()
        let outcome = await ProviderFetch.materialise(url, provider: provider, poll: quick) { seen.add($0) }
        #expect(outcome == .ready)
        #expect(provider.started == 1)
        #expect(seen.value == [0.25, 0.75])
    }

    @Test("No connection is named as such")
    func offline() async {
        let refused = Scripted([.remote, .failed(offline: true)])
        #expect(await ProviderFetch.materialise(url, provider: refused, poll: quick) == .offline)

        let cannotStart = Scripted([.remote], startError: URLError(.notConnectedToInternet))
        #expect(await ProviderFetch.materialise(url, provider: cannotStart, poll: quick) == .offline)
    }

    @Test("Any other provider error is a failure, not an offline notice")
    func failure() async {
        let failing = Scripted([.remote, .failed(offline: false)])
        #expect(await ProviderFetch.materialise(url, provider: failing, poll: quick) == .failed)

        let cannotStart = Scripted([.remote], startError: CocoaError(.fileReadUnknown))
        #expect(await ProviderFetch.materialise(url, provider: cannotStart, poll: quick) == .failed)
    }

    @Test("A provider that neither progresses nor fails times out as a failure")
    func timesOut() async {
        let stuck = Scripted([.downloading(fraction: nil)])
        let outcome = await ProviderFetch.materialise(
            url, provider: stuck, poll: quick, patience: .milliseconds(20)
        )
        #expect(outcome == .failed)
    }

    @Test("Progress keeps the wait alive: a slow download is not a stuck one")
    func progressResetsPatience() async {
        let steps = (1...30).map { ProviderFileState.downloading(fraction: Double($0) / 100) } + [.local]
        let outcome = await ProviderFetch.materialise(
            url, provider: Scripted([.remote] + steps), poll: quick, patience: .milliseconds(10)
        )
        #expect(outcome == .ready)
    }

    // MARK: - On the library

    @MainActor
    private func model(holding row: Publication) -> LibraryModel {
        let model = LibraryModel()
        model.publications = [row]
        model.locations[row.id] = url
        return model
    }

    private func placeholder() -> Publication {
        var row = Publication(
            identity: PublicationIdentity(normalizedPath: "/provider/Issue 1.cbz"),
            format: .cbz, displayTitle: "Issue 1", origin: .inferred
        )
        row.providerState = .notDownloaded
        return row
    }

    @MainActor
    @Test("A fetched item opens as a local row, its job leaves, and the shelf stops saying not downloaded")
    func openedRowIsLocal() async {
        let row = placeholder()
        let model = model(holding: row)
        let result = await model.openProviderItem(row, provider: Scripted([.remote, .local]))

        guard case let .opened(opened, file) = result else {
            Issue.record("not opened: \(result)")
            return
        }
        #expect(opened.providerState == nil)
        #expect(file == url)
        #expect(model.activity.jobs.isEmpty)
        #expect(model.publications.first?.providerState == nil)
    }

    @MainActor
    @Test("An offline provider fails the job with its own sentence and leaves the row as it was")
    func offlineFailsTheJob() async {
        let row = placeholder()
        let model = model(holding: row)
        let result = await model.openProviderItem(row, provider: Scripted([.remote, .failed(offline: true)]))

        #expect(result == .failed(ProviderText.offline))
        #expect(model.activity.jobs.map(\.state) == [.failed])
        #expect(model.activity.jobs.first?.step == ProviderText.offline)
        #expect(model.publications.first?.providerState == .notDownloaded)
    }

    @MainActor
    @Test("A row with no known location fails with the general sentence and starts no job")
    func unknownLocation() async {
        let row = placeholder()
        let model = LibraryModel()
        let result = await model.openProviderItem(row, provider: Scripted([.local]))
        #expect(result == .failed(ProviderText.failed))
        #expect(model.activity.jobs.isEmpty)
    }

    @Test("The reader's open path routes a provider row through the fetch")
    func appSeam() {
        let opening = LibraryFeatureSource.appSource("App/StoryArcAppOpening.swift")
        #expect(opening.contains("guard publication.providerState == nil"))
        #expect(opening.contains("library.openProviderItem(publication)"))
    }
}
