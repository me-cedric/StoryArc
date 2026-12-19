import Foundation
import Audiobookshelf
import Komga
import Persistence
import StoryArcCore
import Testing

@testable import LibraryFeature

/// A Komga or Audiobookshelf book kept from the library is the row it came from, and a keep
/// that fails says so. Android's `ServerBookKeepTest` and `DownloadFoldTest` assert the same.
@MainActor
@Suite("Keeping a server book from the library")
struct ServerBookKeepTests {
    private let sourceID = UUID()

    private func row(_ remoteID: String, format: PublicationFormat = .cbz) -> Publication {
        Publication(
            identity: PublicationIdentity(serverIdentifier: .init(sourceID: sourceID, remoteID: remoteID)),
            format: format,
            displayTitle: "series-1 #1",
            origin: .authoritative,
            sourceID: sourceID
        )
    }

    private func store() throws -> DownloadStore {
        let suite = "app.storyarc.tests.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        let directory = URL.temporaryDirectory.appending(path: suite, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        return DownloadStore(defaults: defaults, directory: directory)
    }

    private func fixture() throws -> URL {
        var directory = URL(fileURLWithPath: #filePath)
        while !FileManager.default.fileExists(atPath: directory.appending(path: "packages/test-fixtures").path) {
            directory.deleteLastPathComponent()
        }
        return directory.appending(path: "packages/test-fixtures/comics/double-page-spread.cbz")
    }

    @Test("A Komga download record names the row it is a copy of")
    func komgaRecordFolds() {
        let record = Download(
            id: KomgaOpening.downloadID("B1", on: sourceID), sourceID: sourceID, title: "series-1 #1",
            remote: URL(string: "https://komga.example/api/v1/books/B1/file")!, mediaType: "", state: .finished
        )
        let file = Publication(
            identity: PublicationIdentity(contentDigest: "abc", normalizedPath: "/tmp/Downloads/x/series-1.cbz"),
            format: .cbz, displayTitle: "series-1", origin: .inferred
        )

        let folded = DownloadFold.described(file, card: nil, record: record)

        #expect(DownloadFold.rowFor([row("book:B1")], downloaded: folded) == 0)
    }

    @Test("A finished Komga download makes its row count as on this device, as one row")
    func adoptedDownloadIsTheRow() async throws {
        let store = try store()
        let queued = Download(
            id: KomgaOpening.downloadID("B1", on: sourceID), sourceID: sourceID, title: "series-1 #1",
            remote: URL(string: "https://komga.example/api/v1/books/B1/file")!,
            mediaType: "application/vnd.comicbook+zip", state: .finished
        )
        let destination = store.location(for: queued.id, mediaType: queued.mediaType, title: queued.title)
        try FileManager.default.createDirectory(
            at: destination.deletingLastPathComponent(), withIntermediateDirectories: true
        )
        try FileManager.default.copyItem(at: fixture(), to: destination)
        store.save(DownloadLibrary().queueing(queued))
        let model = LibraryModel(downloadStore: store)
        let listed = row("book:B1")
        model.publications = [listed]

        await model.adoptDownloads()

        #expect(model.publications.count == 1)
        #expect(model.isOnDevice(listed))
        #expect(model.location(of: listed) != nil)
    }

    @Test("A launch puts a kept book on this device after the server read gives it the row again")
    func launchAdoptsTheKeptBook() async throws {
        let store = try store()
        let queued = Download(
            id: KomgaOpening.downloadID("B1", on: sourceID), sourceID: sourceID, title: "series-1 #1",
            remote: URL(string: "https://komga.example/api/v1/books/B1/file")!,
            mediaType: "application/vnd.comicbook+zip", state: .finished
        )
        let destination = store.location(for: queued.id, mediaType: queued.mediaType, title: queued.title)
        try FileManager.default.createDirectory(
            at: destination.deletingLastPathComponent(), withIntermediateDirectories: true
        )
        try FileManager.default.copyItem(at: fixture(), to: destination)
        store.save(DownloadLibrary().queueing(queued))
        let book = LibraryModel(downloadStore: store)
        // The cached snapshot has the row and no place for it; the stubbed server read hands it back.
        book.publications = [row("book:B1")]

        await book.refreshOnLaunch { $0.adopt(self.row("book:B1"), from: self.sourceID) }

        #expect(book.publications.count == 1)
        #expect(book.isOnDevice(row("book:B1")), "The kept book is not on this device after a launch.")

        // An Audiobookshelf folder has no download record, so only its origin note names it.
        let audio = LibraryModel(downloadStore: store)
        let folder = store.directory.appending(path: "audiobookshelf-li_1/Title", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try AudiobookshelfOrigin(sourceId: sourceID.uuidString, itemId: "li_1", partSeconds: [1]).write(to: folder)
        audio.publications = [row("abs:li_1", format: .audioFolder)]

        await audio.refreshOnLaunch { _ in }

        #expect(audio.isOnDevice(row("abs:li_1", format: .audioFolder)))
    }

    @Test("A kept Komga book and a kept Audiobookshelf book are adopted into their rows at once")
    func keptIsAdopted() throws {
        let store = try store()
        for (remote, format) in [("book:B1", PublicationFormat.cbz), ("abs:li_1", .audioFolder)] {
            let model = LibraryModel(downloadStore: store)
            let listed = row(remote, format: format)
            model.publications = [listed]
            let path = store.directory.appending(path: "\(UUID().uuidString)/kept").path
            var kept = listed
            kept.identity = PublicationIdentity(
                serverIdentifier: .init(sourceID: sourceID, remoteID: remote), normalizedPath: path
            )

            model.adoptKept(kept, at: URL(fileURLWithPath: path))

            #expect(model.publications.count == 1, "\(remote) became a second row.")
            #expect(model.isOnDevice(listed), "\(remote) is not on this device after the keep.")
        }
    }

    @Test("A Komga book the server answers 404 for leaves a failure the page can say")
    func failedKeepSaysWhy() async throws {
        let host = "\(UUID().uuidString.lowercased()).example"
        let address = try #require(KomgaAddress.from(base: "https://\(host)", secret: "key"))
        let credentials = CredentialStore(service: "app.storyarc.tests.\(UUID().uuidString)")
        let reference = CredentialStore.reference(for: sourceID)
        #expect(credentials.save(address.stored, for: reference))
        defer { credentials.remove(reference) }
        let model = LibraryModel()
        model.registry = SourceRegistry(sources: [Source(
            id: sourceID, displayName: "Komga", kind: .komgaServer,
            credentialReference: reference, locator: "https://\(host)"
        )])
        let queue = DownloadQueue(store: try store(), settings: { AppSettings() })
        let listed = row("book:B1")

        let kept = await model.keepServerBook(
            listed, queue: queue, credentials: credentials,
            komga: KomgaClient(address: address, configuration: PathStub.session(host: host, answers: [:]))
        )

        #expect(kept == nil)
        let record = try #require(RemoteMemberResolution.record(of: listed, in: queue.library))
        guard case let .failed(reason, _) = record.state else {
            Issue.record("The record is \(record.state), not a failure.")
            return
        }
        #expect(DownloadFailure(stored: reason) == .http(404))
    }
}
