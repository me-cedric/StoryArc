import Foundation
import Testing

@testable import LibraryFeature

import Catalogue
import Persistence
import StoryArcCore

/// Adding a WebDAV folder: the folder is listed before it is saved, the password goes to the
/// secure store and never to the locator, and a refused password is replaced in place.
/// Android's `WebDavConnection` is the twin.
///
/// Its own stub and `.serialized`, for the reason `WebDavTests` gives.
@MainActor
@Suite(.serialized)
struct WebDavConnectionTests {
    private func connection(
        _ answer: @escaping @Sendable (URLRequest) -> (Int, String),
        store: CredentialStore? = CredentialStore(service: "app.storyarc.tests.\(UUID().uuidString)")
    ) -> WebDavConnection {
        ConnectionStub.answer = answer
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [ConnectionStub.self]
        return WebDavConnection(credentials: store, configuration: configuration)
    }

    private static let listed: @Sendable (URLRequest) -> (Int, String) = { _ in
        (207, #"<?xml version="1.0"?><d:multistatus xmlns:d="DAV:"></d:multistatus>"#)
    }

    @Test func aFolderIsListedBeforeItCanBeSaved() async throws {
        let dav = connection(Self.listed)
        #expect(dav.source() == nil, "nothing is saved before the folder listed")
        dav.address = "http://localhost:4450/dav"
        await dav.connect()
        #expect(dav.step == .confirmed(name: "localhost/dav"))
        let source = try #require(dav.source())
        #expect(source.kind == .networkShare)
        #expect(source.locator == "http://localhost:4450/dav")
        #expect(source.credentialReference == nil, "a guest folder has no secret")
    }

    @Test func thePasswordGoesToTheSecureStoreAndNeverToTheLocator() async throws {
        let store = CredentialStore(service: "app.storyarc.tests.\(UUID().uuidString)")
        let dav = connection(Self.listed, store: store)
        dav.address = "https://nas.example.com/dav"
        dav.user = "ann"
        dav.password = "s3cret"
        await dav.connect()
        let source = try #require(dav.source())
        #expect(source.locator == "https://ann@nas.example.com/dav")
        let reference = try #require(source.credentialReference)
        let stored = try #require(store.secret(for: reference))
        #expect(OpdsCredential(stored: stored) == .basic(user: "ann", password: "s3cret"))
        #expect(!(source.locator ?? "").contains("s3cret"))
    }

    @Test func aPasswordThatCannotBeStoredSavesNothing() async {
        let dav = connection(Self.listed, store: nil)
        dav.address = "https://nas.example.com/dav"
        dav.user = "ann"
        dav.password = "s3cret"
        await dav.connect()
        #expect(dav.source() == nil)
        #expect(failure(dav) != nil)
    }

    @Test func eachFailureIsItsOwnStep() async {
        let cases: [(Int, String)] = [(401, ""), (404, ""), (200, "<html/>")]
        var messages: Set<String> = []
        for (status, body) in cases {
            let dav = connection { _ in (status, body) }
            dav.address = "https://nas.example.com/dav"
            await dav.connect()
            #expect(failure(dav) != nil, "\(status)")
            messages.insert(failure(dav) ?? "")
            #expect(dav.source() == nil)
        }
        #expect(messages.count == 3, "three causes, three sentences")

        let notAnAddress = connection(Self.listed)
        notAnAddress.address = "smb://nas/share"
        await notAnAddress.connect()
        #expect(failure(notAnAddress) != nil, "an smb address is not a folder")
    }

    @Test func clearTextCredentialsOffTheLocalNetworkAreRefusedBeforeAnyRequest() async {
        let asked = Counter()
        let dav = connection { _ in asked.hits.append(1); return (207, "") }
        dav.address = "http://nas.example.com/dav"
        dav.user = "ann"
        dav.password = "pw"
        await dav.connect()
        #expect(failure(dav) != nil)
        #expect(asked.hits.isEmpty)
    }

    @Test func aRefusedPasswordIsReplacedInPlaceAndComesBackBlank() async throws {
        let id = UUID()
        let old = Source(
            id: id, displayName: "Comics", kind: .networkShare, state: .unauthorized(reason: "refused"),
            credentialReference: "ref-1", locator: "https://ann@nas.example.com/dav"
        )
        let store = CredentialStore(service: "app.storyarc.tests.\(UUID().uuidString)")
        let dav = connection(Self.listed, store: store)
        dav.prefill(from: old)
        #expect(dav.address == "https://nas.example.com/dav")
        #expect(dav.user == "ann")
        #expect(dav.password.isEmpty)
        dav.password = "new"
        await dav.connect()
        let replaced = try #require(dav.source())
        #expect(replaced.id == id)
        #expect(replaced.credentialReference == "ref-1")
        #expect(store.secret(for: "ref-1") != nil)
    }

    private func failure(_ dav: WebDavConnection) -> String? {
        if case let .failed(message) = dav.step { return message }
        return nil
    }

    private final class Counter: @unchecked Sendable { var hits: [Int] = [] }
}

private final class ConnectionStub: URLProtocol {
    nonisolated(unsafe) static var answer: (@Sendable (URLRequest) -> (Int, String))?

    override static func canInit(with request: URLRequest) -> Bool { true }
    override static func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let (status, body) = Self.answer?(request), let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: "HTTP/1.1", headerFields: [:])
        else {
            client?.urlProtocol(self, didFailWithError: URLError(.cannotConnectToHost))
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}
