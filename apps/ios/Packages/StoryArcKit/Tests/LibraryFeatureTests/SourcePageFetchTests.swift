import Foundation
import Testing

import Catalogue
import Formats
@testable import LibraryFeature
import Persistence
import StoryArcCore

/// A page of an OPDS-PSE stream is fetched under the same rules as every streamed read, and
/// its response is untrusted input. Android's `SourcePageFetchTest` asserts the same cases.
@Suite("The page-stream fetch", .serialized)
@MainActor
struct SourcePageFetchTests {
    private final class Stub: URLProtocol, @unchecked Sendable {
        nonisolated(unsafe) static var authorization: String?
        nonisolated(unsafe) static var status = 200
        nonisolated(unsafe) static var body = Data([1, 2, 3])
        nonisolated(unsafe) static var landedAt: URL?
        nonisolated(unsafe) static var declaredLength: String?

        override static func canInit(with request: URLRequest) -> Bool { true }
        override static func canonicalRequest(for request: URLRequest) -> URLRequest { request }

        override func startLoading() {
            Self.authorization = request.value(forHTTPHeaderField: "Authorization")
            var headers: [String: String] = [:]
            if let length = Self.declaredLength { headers["Content-Length"] = length }
            guard let from = Self.landedAt ?? request.url,
                  let response = HTTPURLResponse(
                      url: from, statusCode: Self.status, httpVersion: "HTTP/1.1", headerFields: headers
                  )
            else {
                client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
                return
            }
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: Self.body)
            client?.urlProtocolDidFinishLoading(self)
        }

        override func stopLoading() {}
    }

    private func transport(
        sources: [Source] = [], credentials: CredentialStore? = nil,
        status: Int = 200, body: Data = Data([1, 2, 3]), landedAt: URL? = nil, declaredLength: String? = nil
    ) -> SourceRangeTransport {
        Stub.authorization = nil
        Stub.status = status
        Stub.body = body
        Stub.landedAt = landedAt
        Stub.declaredLength = declaredLength
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [Stub.self]
        return SourceRangeTransport(
            pins: CertificatePins(), credentials: credentials, sources: { sources },
            configuration: configuration
        )
    }

    private let page = URL(string: "https://library.example/pse/1/0")!

    @Test func aPageComesBack() async throws {
        #expect(try await transport().page(page) == Data([1, 2, 3]))
    }

    @Test func theCredentialTravelsOnlyToItsOwnOrigin() async throws {
        let credentials = CredentialStore(service: "app.storyarc.tests.\(UUID().uuidString)")
        let id = UUID()
        let reference = CredentialStore.reference(for: id)
        #expect(credentials.save(OpdsCredential.bearer(token: "abc123").stored, for: reference))
        defer { credentials.remove(reference) }
        let source = Source(
            id: id, displayName: "Library", kind: .opdsCatalog,
            credentialReference: reference, locator: "https://library.example"
        )
        let same = transport(sources: [source], credentials: credentials)
        _ = try await same.page(page)
        #expect(Stub.authorization == "Bearer abc123")

        let other = transport(sources: [source], credentials: credentials)
        _ = try await other.page(try #require(URL(string: "https://elsewhere.invalid/pse/1/0")))
        #expect(Stub.authorization == nil)
    }

    @Test func aNonWebAddressIsRefusedBeforeARequest() async throws {
        let transport = transport()
        await #expect(throws: SourceRangeTransportError.unfetchable) {
            _ = try await transport.page(try #require(URL(string: "file:///etc/passwd")))
        }
    }

    @Test func aStepDownToCleartextIsRefused() async throws {
        let transport = transport(landedAt: URL(string: "http://library.example/pse/1/0"))
        await #expect(throws: SourceRangeTransportError.downgraded) { _ = try await transport.page(page) }
    }

    @Test func aStatusThatIsNotASuccessIsRefused() async throws {
        let transport = transport(status: 404)
        await #expect(throws: PageStreamError.refused(status: 404)) { _ = try await transport.page(page) }
    }

    @Test func aBodyOverTheLimitIsRefused() async throws {
        let transport = transport(body: Data(count: 10))
        await #expect(throws: PageStreamError.tooLarge) { _ = try await transport.page(page, maxBytes: 4) }
    }

    @Test func aDeclaredLengthOverTheLimitIsRefusedBeforeTheBody() async throws {
        let transport = transport(body: Data(count: 2), declaredLength: "999999")
        await #expect(throws: PageStreamError.tooLarge) { _ = try await transport.page(page, maxBytes: 4) }
    }
}
