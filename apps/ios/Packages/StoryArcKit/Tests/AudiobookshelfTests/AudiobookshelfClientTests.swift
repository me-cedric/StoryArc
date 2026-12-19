import Foundation
import StoryArcCore
import Synchronization
import Testing

@testable import Audiobookshelf

/// The client against a stubbed transport that answers with the recorded JSON of ``AbsFixtures``.
/// Android's `AudiobookshelfClientTest` makes the same claims against a local server.
@Suite(.serialized)
struct AudiobookshelfClientTests {
    private static let address = URL(string: "https://abs.example.test")!
    private static let account = AudiobookshelfAccount(address: address, user: "root", token: "tok123")

    private func client(_ reply: @escaping @Sendable (URLRequest) -> (Int, String)) -> AudiobookshelfClient {
        Stub.reply.withLock { $0 = reply }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [Stub.self]
        return AudiobookshelfClient(configuration: configuration)
    }

    private static func answer(_ request: URLRequest) -> (Int, String) {
        let path = request.url?.path() ?? ""
        let authorized = request.value(forHTTPHeaderField: "Authorization") == "Bearer tok123"
        if path == "/login" {
            let sent = request.bodyText
            return sent.contains(#""password":"pw""#) ? (200, AbsFixtures.login) : (401, "Unauthorized")
        }
        guard authorized else { return (401, "Unauthorized") }
        switch path {
        case "/api/libraries": return (200, AbsFixtures.libraries)
        case "/api/libraries/lib_1/items": return (200, AbsFixtures.items)
        case "/api/items/li_1": return (200, AbsFixtures.item)
        case "/api/me/progress/li_1": return (200, AbsFixtures.progress)
        case "/api/me/sync-local-progress": return (200, "{}")
        default: return (404, "Not found")
        }
    }

    @Test func loginGivesTheTokenAndAWrongPasswordIsRefused() async throws {
        let abs = client(Self.answer)

        let account = try await abs.login(address: Self.address, user: "root", password: "pw")
        #expect(account == Self.account)
        await #expect(throws: AbsError.refused) {
            try await abs.login(address: Self.address, user: "root", password: "no")
        }
    }

    @Test func onlyBookLibrariesAreListed() async throws {
        #expect(try await client(Self.answer).libraries(Self.account).map(\.id) == ["lib_1"])
    }

    @Test func aPageOfBooksReadsTitleAuthorAndNarrator() async throws {
        let page = try await client(Self.answer).items(Self.account, library: "lib_1")

        #expect(page.total == 1)
        let book = try #require(page.results.first)
        #expect([book.title, book.author, book.narrator] == ["Wizards First Rule", "Terry Goodkind", "Sam Tsoutsouvas"])
        #expect(book.media.duration == 12000.946)
    }

    @Test func aBookDetailHoldsItsFilesInOrderAndItsChapters() async throws {
        let media = try await client(Self.answer).item(Self.account, id: "li_1").media

        #expect(media.audioFiles.map(\.ino) == ["11", "12"])
        #expect(media.audioFiles.map(\.duration) == [100, 200])
        #expect(media.chapters.map(\.title) == ["One", "Two"])
        #expect(media.chapters[0].end == 150.5)
    }

    @Test func progressIsReadAndABookWithNoRecordIsNil() async throws {
        let abs = client(Self.answer)

        let found = try await abs.progress(Self.account, id: "li_1")
        #expect(found == AbsProgress(currentTime: 150, duration: 300, isFinished: false, lastUpdate: 1_668_330_152_157))
        #expect(try await abs.progress(Self.account, id: "li_9") == nil)
    }

    @Test func aPushSendsTimeDurationFractionAndTheFinishedFlag() async throws {
        let seen = Mutex<URLRequest?>(nil)
        try await client { request in
            seen.withLock { $0 = request }
            return (200, "{}")
        }.push(Self.account, id: "li_1", currentTime: 75, duration: 300, finished: false)

        let request = try #require(seen.withLock { $0 })
        #expect(request.httpMethod == "POST")
        #expect(request.url?.path() == "/api/me/sync-local-progress")
        let text = request.bodyText
        #expect(text.contains(#""libraryItemId":"li_1""#) && text.contains(#""progress":0.25"#))
        #expect(text.contains(#""isFinished":false"#) && text.contains(#""currentTime":75"#))
    }

    @Test func anExpiredTokenIsRefusedAndAnUnreadableAnswerIsUnreachable() async {
        let old = AudiobookshelfAccount(address: Self.address, user: "root", token: "old")
        await #expect(throws: AbsError.refused) { try await client(Self.answer).libraries(old) }
        await #expect(throws: AbsError.unreachable) { try await client { _ in (200, "nope") }.libraries(Self.account) }
        await #expect(throws: AbsError.unreachable) { try await client { _ in (500, "{}") }.libraries(Self.account) }
    }

    @Test func aRedirectIsNotFollowedAndSendsNoTokenToTheOtherOrigin() async {
        let hosts = Mutex<[String]>([])
        let moved = client { request in
            hosts.withLock { $0.append(request.url?.host() ?? "") }
            return request.url?.host() == "abs.example.test" ? (302, "") : (200, "{}")
        }

        await #expect(throws: AbsError.unreachable) { try await moved.libraries(Self.account) }

        #expect(hosts.withLock { $0 } == ["abs.example.test"])
    }

    @Test func aPullThatFailsIsUnansweredAndOnlyANotFoundIsAnAnswerOfNoRecord() async throws {
        let origin = AudiobookshelfOrigin(
            sourceId: "s", item: try JSONDecoder().decode(AbsItem.self, from: Data(AbsFixtures.item.utf8)))
        let identity = PublicationIdentity(contentDigest: "a")
        for status in [500, 403] {
            let failing = client { _ in (status, "no") }
            let pulled = await AudiobookshelfSync.pull(
                client: failing, account: Self.account, origin: origin, identity: identity, local: nil)
            #expect(!pulled.answered)
        }
        let none = client { _ in (404, "Not found") }
        let pulled = await AudiobookshelfSync.pull(
            client: none, account: Self.account, origin: origin, identity: identity, local: nil)
        #expect(pulled.answered && pulled.save == nil)
    }

    @Test func anUnsafeAddressSendsNothing() async throws {
        for text in ["file:///etc/hosts", "ftp://abs.example.test", "http://abs.example.test"] {
            let address = try #require(URL(string: text))
            #expect(!AudiobookshelfAccount.accepts(address))
            let account = AudiobookshelfAccount(address: address, user: "root", token: "t")
            await #expect(throws: AbsError.unreachable) { try await client { _ in (200, "{}") }.libraries(account) }
        }
        for text in ["https://abs.example.test", "http://192.168.1.4:13378", "http://nas.local", "HTTP://localhost"] {
            #expect(try AudiobookshelfAccount.accepts(#require(URL(string: text))))
        }
    }

    @Test func aJSONAnswerOverFourMebibytesIsNoAnswer() async {
        let large = client { _ in (200, String(repeating: " ", count: 4 * 1024 * 1024 + 1)) }

        await #expect(throws: AbsError.unreachable) { try await large.libraries(Self.account) }
    }
}

extension URLRequest {
    fileprivate var bodyText: String { String(bytes: bodyData, encoding: .utf8) ?? "" }

    /// `URLProtocol` receives a body as a stream, not as `httpBody`.
    fileprivate var bodyData: Data {
        if let httpBody { return httpBody }
        guard let stream = httpBodyStream else { return Data() }
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buffer = [UInt8](repeating: 0, count: 1024)
        while stream.hasBytesAvailable {
            let read = stream.read(&buffer, maxLength: buffer.count)
            if read <= 0 { break }
            data.append(buffer, count: read)
        }
        return data
    }
}

// Not `final`: `URLProtocol` is overridden through `class` methods.
private class Stub: URLProtocol, @unchecked Sendable {
    static let reply = Mutex<@Sendable (URLRequest) -> (Int, String)>({ _ in (200, "{}") })

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}

    override func startLoading() {
        let (status, body) = Self.reply.withLock { $0 }(request)
        guard let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { return }
        if status == 302, let other = URL(string: "https://other.example.test/x") {
            client?.urlProtocol(self, wasRedirectedTo: URLRequest(url: other), redirectResponse: response)
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
}
