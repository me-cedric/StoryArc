import Foundation
import Testing

import Persistence
import StoryArcCore
@testable import Komga
@testable import LibraryFeature

/// The same cases as Android's `KomgaSyncTest`.
@Suite("Komga sync")
struct KomgaSyncTests {
    private let sourceId = UUID().uuidString
    private let origin: KomgaOrigin
    private let identity: PublicationIdentity
    private let store = KomgaProgressStore(defaults: UserDefaults(suiteName: UUID().uuidString) ?? .standard)

    init() {
        origin = KomgaOrigin(sourceId: sourceId, bookId: "b1", pages: 60)
        identity = PublicationIdentity(serverIdentifier: origin.serverIdentifier)
    }

    private func book(page: Int) throws -> KomgaBook {
        let media = #""media":{"status":"READY","pagesCount":60}"#
        let json = #"{"id":"b1","name":"b1",\#(media),"readProgress":{"page":\#(page),"completed":false}}"#
        return try JSONDecoder().decode(KomgaBook.self, from: Data(json.utf8))
    }

    private func pull(
        server page: Int, local index: Int
    ) async throws -> (requests: [String], saved: ReadingProgress?) {
        let host = "\(UUID().uuidString.lowercased()).example"
        let sent = SyncStubLog()
        let configuration = SyncStub.session(host: host, log: sent)
        let address = try #require(KomgaAddress.from(base: "https://\(host)", secret: "key"))
        let progress = try ProgressStore.inMemory()
        store.remember(origin, for: identity.stableID)
        try await progress.save(ReadingProgress(
            identity: identity, position: .page(index: index, of: 60), updatedAt: Date()
        ))
        store.hold(KomgaUnsent(origin: origin, page: index + 1, completed: false))
        await KomgaSync.pull(
            [try book(page: page)], of: sourceId, to: address, in: store, into: progress,
            configuration: configuration
        )
        return (sent.all, try await progress.progress(forStableID: identity.stableID))
    }

    @Test("A held write is dropped when the server is further, and the server position is kept")
    func serverWinsDropsTheHeldWrite() async throws {
        let result = try await pull(server: 50, local: 9)
        #expect(result.requests.isEmpty)
        #expect(store.unsent().isEmpty)
        #expect(result.saved?.position == .page(index: 49, of: 60))
        #expect(result.saved?.syncedPosition == result.saved?.position)
    }

    @Test("A held write is still sent when this device is further")
    func localWinsSendsTheHeldWrite() async throws {
        let result = try await pull(server: 5, local: 29)
        #expect(result.requests == ["PATCH /api/v1/books/b1/read-progress"])
        #expect(store.unsent().isEmpty)
        #expect(result.saved?.position == .page(index: 29, of: 60))
    }
}

final class SyncStubLog: @unchecked Sendable {
    private let lock = NSLock()
    private var seen: [String] = []
    var all: [String] { lock.withLock { seen } }
    func add(_ text: String) { lock.withLock { seen.append(text) } }
}

/// Answers 204 to every request and writes down what was asked, per host.
final class SyncStub: URLProtocol {
    private static let lock = NSLock()
    nonisolated(unsafe) private static var logs: [String: SyncStubLog] = [:]

    nonisolated(unsafe) private static var books: [String: Data] = [:]

    /// `book` is what a GET answers with; without it a GET is answered with no body.
    static func session(host: String, log: SyncStubLog, book: Data? = nil) -> URLSessionConfiguration {
        lock.withLock {
            logs[host] = log
            books[host] = book
        }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [SyncStub.self]
        return configuration
    }

    override static func canInit(with request: URLRequest) -> Bool { true }
    override static func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        if let host = request.url?.host(), let log = Self.lock.withLock({ Self.logs[host] }) {
            log.add("\(request.httpMethod ?? "") \(request.url?.path() ?? "")")
        }
        let host = request.url?.host() ?? ""
        let body = request.httpMethod == "GET" ? Self.lock.withLock { Self.books[host] } : nil
        guard let url = request.url,
              let response = HTTPURLResponse(
                  url: url, statusCode: body == nil ? 204 : 200, httpVersion: "HTTP/1.1", headerFields: [:]
              )
        else { return client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse)) ?? () }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        if let body { client?.urlProtocol(self, didLoad: body) }
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}
