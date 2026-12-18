import Foundation
import Synchronization
import Testing

@testable import Kosync

/// The client against a stubbed transport that answers as `scripts/kosync-server.mjs` does.
/// Android's `KosyncClientTest` makes the same claims against a local server.
@Suite(.serialized)
struct KosyncClientTests {
    private static let account = KosyncAccount(
        address: URL(string: "https://sync.example.test")!, user: "ada", key: "key", deviceID: "device")

    private func client(
        _ account: KosyncAccount = KosyncClientTests.account,
        _ reply: @escaping @Sendable (URLRequest) -> (Int, String)
    ) -> KosyncClient {
        Stub.reply.withLock { $0 = reply }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [Stub.self]
        return KosyncClient(account: account, configuration: configuration)
    }

    @Test func aPulledRecordIsParsedAndAnUnknownBookIsNoRecord() async throws {
        let found = client { request in
            request.url?.lastPathComponent == "abc"
                ? (200, #"{"document":"abc","progress":"7","percentage":0.5,"device":"KOReader","device_id":"x"}"#)
                : (200, "{}")
        }

        let record = try await found.progress(of: "abc")
        let none = try await found.progress(of: "unknown")

        let expected = KosyncRemote(
            document: "abc", progress: "7", percentage: 0.5, device: "KOReader", deviceID: "x")
        #expect(record == expected)
        #expect(none == nil)
    }

    @Test func aPushSendsTheHeadersKOReaderReads() async throws {
        let seen = Mutex<URLRequest?>(nil)
        try await client { request in
            seen.withLock { $0 = request }
            return (200, "{}")
        }.push(document: "abc", progress: "3", percentage: 0.25)

        let request = try #require(seen.withLock { $0 })
        #expect(request.httpMethod == "PUT")
        #expect(request.value(forHTTPHeaderField: "x-auth-user") == "ada")
        #expect(request.value(forHTTPHeaderField: "x-auth-key") == "key")
    }

    @Test func aWrongKeyIsRefused() async {
        let refused = client { _ in (401, "{}") }

        await #expect(throws: KosyncError.refused) { try await refused.authorize() }
    }

    @Test func aServerErrorIsUnreachable() async {
        let broken = client { _ in (500, "{}") }

        await #expect(throws: KosyncError.unreachable) { try await broken.authorize() }
    }

    @Test func aPullGivesUpAfterFourSecondsAndAPushAfterFifteen() {
        #expect(KosyncRequest.progress(of: "abc", Self.account).timeoutInterval == 4)
        #expect(KosyncRequest.authorize(Self.account).timeoutInterval == 15)
    }

    @Test func aRedirectIsNotFollowedAndSendsNoKeyToTheOtherOrigin() async {
        let hosts = Mutex<[String]>([])
        let moved = client { request in
            hosts.withLock { $0.append(request.url?.host() ?? "") }
            return request.url?.host() == "sync.example.test" ? (302, "") : (200, "{}")
        }

        await #expect(throws: KosyncError.unreachable) { try await moved.progress(of: "abc") }

        #expect(hosts.withLock { $0 } == ["sync.example.test"])
    }

    @Test func anUnsafeAddressIsUnreachable() async throws {
        for text in ["file:///etc/hosts", "ftp://sync.example.test", "http://sync.example.test"] {
            let address = try #require(URL(string: text))
            #expect(!KosyncAccount.accepts(address))
            let account = KosyncAccount(address: address, user: "ada", key: "key", deviceID: "d")
            await #expect(throws: KosyncError.unreachable) {
                try await client(account) { _ in (200, "{}") }.push(document: "abc", progress: "1", percentage: 0.1)
            }
        }
        let allowed = ["https://sync.example.test", "http://192.168.1.4:5002", "http://nas.local", "HTTP://localhost"]
        for text in allowed {
            #expect(try KosyncAccount.accepts(#require(URL(string: text))))
        }
    }

    @Test func anAnswerOverOneMebibyteIsNoAnswer() async {
        let large = client { _ in (200, String(repeating: " ", count: 1024 * 1024 + 1)) }

        await #expect(throws: KosyncError.unreachable) { try await large.progress(of: "abc") }
    }

    // A pull that did not hear from the server must not let the reader's position 0 overwrite it.

    @Test func anAnsweredPullLetsTheBookPushWhetherTheServerHasARecordOrNot() async {
        let first = URL(filePath: "/books/a.cbz")
        let second = URL(filePath: "/books/b.cbz")
        #expect(!KosyncSync.mayPush(first))

        let found = await KosyncSync.ask(
            client { _ in (200, #"{"document":"doc","progress":"6","percentage":0.5}"#) },
            file: first, document: "doc", hadLocal: false)
        #expect(found?.percentage == 0.5)
        #expect(KosyncSync.mayPush(first))

        let none = await KosyncSync.ask(client { _ in (404, "{}") }, file: second, document: "doc", hadLocal: false)
        #expect(none == nil)
        #expect(KosyncSync.mayPush(second))
    }

    @Test func aPullThatFailedDoesNotLetABookWithoutALocalRecordPush() async {
        let file = URL(filePath: "/books/c.cbz")

        let failed = await KosyncSync.ask(client { _ in (500, "{}") }, file: file, document: "doc", hadLocal: false)

        #expect(failed == nil)
        #expect(!KosyncSync.mayPush(file))
    }

    @Test func aPullThatFailedStillLetsABookPushWhenALocalRecordExistedBefore() async {
        let file = URL(filePath: "/books/d.cbz")

        _ = await KosyncSync.ask(client { _ in (500, "{}") }, file: file, document: "doc", hadLocal: true)

        #expect(KosyncSync.mayPush(file))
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
