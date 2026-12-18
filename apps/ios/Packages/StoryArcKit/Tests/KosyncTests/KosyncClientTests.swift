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

    private func client(_ reply: @escaping @Sendable (URLRequest) -> (Int, String)) -> KosyncClient {
        Stub.reply.withLock { $0 = reply }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [Stub.self]
        return KosyncClient(account: Self.account, configuration: configuration)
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
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
}
