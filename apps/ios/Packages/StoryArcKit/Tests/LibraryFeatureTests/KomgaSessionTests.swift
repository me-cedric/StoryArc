import Foundation
import Testing

import Persistence
import StoryArcCore
@testable import Komga
@testable import LibraryFeature

/// A book opened from the library reports as one opened from the Komga browser does, once the
/// server has answered for it. Android's `KomgaSessionTest` asserts the same.
@MainActor
@Suite("Komga session")
struct KomgaSessionTests {
    private let sourceId = UUID().uuidString
    private let store = KomgaProgressStore(defaults: UserDefaults(suiteName: UUID().uuidString) ?? .standard)

    /// A kept book: its origin is filed under the kept file's id, and the library row, which the
    /// reader opens, has only the server's.
    private func keep(_ progress: ProgressStore) async throws -> PublicationIdentity {
        let origin = KomgaOrigin(sourceId: sourceId, bookId: "b1", pages: 60)
        store.remember(origin, for: "path:/Downloads/b1/b1.cbz")
        let row = PublicationIdentity(serverIdentifier: origin.serverIdentifier)
        // The server is further, so the open takes its page and sends nothing.
        try await progress.save(KomgaExchange.settled(
            ReadingProgress(identity: row, position: .page(index: 9, of: 60), updatedAt: Date())
        ))
        return row
    }

    private func close(
        answered: Bool
    ) async throws -> (requests: [String], held: Int) {
        let host = "\(UUID().uuidString.lowercased()).example"
        let log = SyncStubLog()
        let page = #"{"id":"b1","name":"b1","media":{"status":"READY","pagesCount":60},"#
            + #""readProgress":{"page":30,"completed":false}}"#
        let configuration = SyncStub.session(host: host, log: log, book: answered ? Data(page.utf8) : nil)
        let address = try #require(KomgaAddress.from(base: "https://\(host)", secret: "key"))
        let progress = try ProgressStore.inMemory()
        let row = try await keep(progress)
        let session = KomgaSession(configuration: configuration)

        await session.opened(row, to: address, in: store, into: progress)
        #expect(log.all.filter { $0.hasPrefix("PATCH") }.isEmpty, "The pull wrote: \(log.all)")
        try await progress.save(ReadingProgress(identity: row, position: .page(index: 34, of: 60), updatedAt: Date()))
        await session.closed(row, to: address, in: store, progress: progress)
        return (log.all.filter { $0.hasPrefix("PATCH") }, store.unsent().count)
    }

    @Test("A save after an answered pull is one write")
    func answeredPullThenWrite() async throws {
        let result = try await close(answered: true)
        #expect(result.requests == ["PATCH /api/v1/books/b1/read-progress"])
        #expect(result.held == 0)
    }

    @Test("A save before any pull was answered is held, and nothing is sent")
    func unansweredPullHolds() async throws {
        let result = try await close(answered: false)
        #expect(result.requests.isEmpty)
        #expect(result.held == 1)
    }
}
