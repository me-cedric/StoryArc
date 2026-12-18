import Foundation
import Testing

@testable import Catalogue

/// `network-share`'s *WebDAV transport*: the address rules, the parse of an untrusted answer,
/// and the client against a stubbed transport. Android's `WebDavTest` asserts the same cases.
///
/// Its own stub and its own suite, because `.serialized` orders tests inside one suite and
/// nothing between two that share a process-wide `URLProtocol`.
@Suite(.serialized)
struct WebDavTests {
    // MARK: - The address

    @Test func aMissingSchemeIsCompletedToHttpsAndNeverToHttp() {
        #expect(WebDavAddress.parse("nas.example.com/dav/")?.url == "https://nas.example.com/dav")
        #expect(WebDavAddress.parse("http://nas.local:8080/dav")?.url == "http://nas.local:8080/dav")
    }

    @Test func anAddressThatIsNotAFolderIsRefused() {
        #expect(WebDavAddress.parse("") == nil)
        #expect(WebDavAddress.parse("smb://nas/share") == nil)
        #expect(WebDavAddress.parse("https://nas/dav?x=1") == nil)
        #expect(WebDavAddress.parse("https://nas/my dav") == nil)
    }

    @Test func theLocatorKeepsTheUserNameAndNeverThePassword() throws {
        let address = try #require(
            WebDavAddress.parse("https://nas.example.com/remote.php/dav/files/ann", username: "ann", password: "s3cret")
        )
        #expect(address.locator == "https://ann@nas.example.com/remote.php/dav/files/ann")
        #expect(!address.locator.contains("s3cret"))
        let back = try #require(WebDavAddress.fromLocator(address.locator, password: "s3cret"))
        #expect(back.username == "ann")
        #expect(back.password == "s3cret")
        #expect(back.url == address.url)
        #expect(WebDavAddress.fromLocator("smb://nas/share", password: nil) == nil)
    }

    @Test func basicTravelsOverHttpsAndOverHttpOnlyOnTheLocalNetwork() throws {
        func refused(_ url: String, user: String? = "ann") throws -> Bool {
            try #require(WebDavAddress.parse(url, username: user, password: "pw")).refusesClearTextCredentials
        }
        #expect(try !refused("https://nas.example.com/dav"))
        #expect(try !refused("http://nas.local/dav"))
        #expect(try !refused("http://nas/dav"))
        #expect(try !refused("http://192.168.1.20:8080/dav"))
        #expect(try !refused("http://10.0.0.5/dav"))
        #expect(try !refused("http://172.20.1.1/dav"))
        #expect(try !refused("http://localhost:4450/dav"))
        #expect(try refused("http://nas.example.com/dav"))
        #expect(try refused("http://8.8.8.8/dav"))
        #expect(try refused("http://172.32.1.1/dav"))
        #expect(try !refused("http://nas.example.com/dav", user: nil), "a guest is never refused")
    }

    @Test func aFileAddressIsEncodedOneComponentAtATime() throws {
        let address = try #require(WebDavAddress.parse("https://nas.example.com/dav"))
        #expect(address.url(for: "/dav/Dr Strange/Issue #1.cbz")?.absoluteString
            == "https://nas.example.com/dav/Dr%20Strange/Issue%20%231.cbz")
    }

    // MARK: - The parse

    private let origin: OpdsOrigin = {
        guard let origin = URL(string: "http://nas/").flatMap(OpdsOrigin.init(url:)) else { preconditionFailure() }
        return origin
    }()

    private func parse(_ xml: String, folder: String = "/dav/comics") throws -> [WebDavEntry] {
        try WebDavListing.parse(Data(xml.utf8), folder: folder, origin: origin)
    }

    @Test func aListingGivesFoldersAndFilesWithoutTheFolderItself() throws {
        let entries = try parse(Self.listing)
        #expect(entries.map(\.name) == ["Batman", "Issue 1.cbz"])
        #expect(entries[0].isDirectory)
        #expect(entries[0].path == "/dav/comics/Batman")
        #expect(entries[1].length == 1234)
        #expect(entries[1].path == "/dav/comics/Issue 1.cbz")
    }

    @Test func aPropertyTheServerCouldNotGiveIsIgnored() throws {
        let missing = Self.response(
            "/dav/comics/a.cbz", "<d:getcontentlength>99</d:getcontentlength>", status: "HTTP/1.1 404 Not Found"
        )
        let xml = Self.wrap(missing)
        #expect(try parse(xml).first?.length == 0)
    }

    @Test func aDocumentTypeIsRefused() {
        let xml = #"<?xml version="1.0"?><!DOCTYPE x [<!ENTITY a "aaaa"><!ENTITY b "&a;&a;&a;&a;">]>"#
            + (Self.listing.components(separatedBy: "?>").last ?? "")
        #expect(throws: WebDavError.hostile) { try parse(xml) }
    }

    @Test func anExternalEntityIsRefusedAndReadsNothing() {
        let xml = #"<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]>"#
            + #"<d:multistatus xmlns:d="DAV:">&e;</d:multistatus>"#
        #expect(throws: WebDavError.hostile) { try parse(xml) }
    }

    @Test func aDeclarationPastTheScannedPrefixIsStillRefused() {
        let padding = String(repeating: " ", count: 70_000)
        let xml = #"<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">"# + padding + #"</d:multistatus>"#
        // Not a declaration, so it parses; the point is that the parser, not the scan, is the last gate.
        #expect(throws: Never.self) { try parse(xml) }
        let hidden = #"<?xml version="1.0"?><!-- "# + padding
            + #" --><!DOCTYPE x [<!ENTITY e "x">]><d:multistatus xmlns:d="DAV:"/>"#
        #expect(throws: WebDavError.hostile) { try parse(hidden) }
    }

    @Test func moreThanTheEntryCapIsRefused() {
        let many = (0 ... WebDavListing.maxEntries).map { Self.response("/dav/comics/f\($0).cbz", "") }.joined()
        #expect(throws: WebDavError.hostile) { try parse(Self.wrap(many)) }
    }

    @Test func anElementNestedTooDeepIsRefused() {
        let depth = WebDavListing.maxDepth + 1
        let deep = String(repeating: "<a>", count: depth) + String(repeating: "</a>", count: depth)
        #expect(throws: WebDavError.hostile) { try parse(#"<d:multistatus xmlns:d="DAV:">\#(deep)</d:multistatus>"#) }
    }

    @Test func anHrefOutsideTheFolderOrOnAnotherHostIsDropped() throws {
        let xml = Self.wrap(
            Self.response("/dav/comics", "") + Self.response("/etc/passwd", "")
                + Self.response("/dav/comics/../secret", "")
                + Self.response("/dav/comics/Batman/deep.cbz", "")
                + Self.response("http://elsewhere.example/dav/comics/x.cbz", "")
                + Self.response("http://nas/dav/comics/ok%20name.cbz", "")
        )
        #expect(try parse(xml).map(\.name) == ["ok name.cbz"])
    }

    @Test func brokenXmlIsRefusedNotCrashed() {
        #expect(throws: WebDavError.hostile) { try parse("<d:multistatus") }
    }

    // MARK: - The client

    private func client(
        address: String = "http://localhost:4450/dav/comics",
        user: String? = nil,
        _ stub: @escaping @Sendable (URLRequest) -> WebDavStub.Answer
    ) throws -> WebDavClient {
        WebDavStub.answer = stub
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [WebDavStub.self]
        let parsed = try #require(WebDavAddress.parse(address, username: user, password: user == nil ? nil : "pw"))
        return WebDavClient(address: parsed, configuration: configuration)
    }

    private func multi(_ request: URLRequest) -> WebDavStub.Answer {
        .answer(status: 207, headers: [:], body: Data(Self.listing.utf8))
    }

    @Test func aFolderIsListedWithOnePropfindOfDepthOne() async throws {
        let seen = Seen()
        let client = try client { request in
            seen.method = request.httpMethod
            seen.depth = request.value(forHTTPHeaderField: "Depth")
            seen.path = request.url?.path
            seen.authorization = request.value(forHTTPHeaderField: "Authorization")
            return .answer(status: 207, headers: [:], body: Data(Self.listing.utf8))
        }
        let entries = try await client.list()
        #expect(entries.map(\.name) == ["Batman", "Issue 1.cbz"])
        #expect(seen.method == "PROPFIND")
        #expect(seen.depth == "1")
        #expect(seen.path == "/dav/comics")
        #expect(seen.authorization == nil)
    }

    @Test func theCredentialIsSentAsBasic() async throws {
        let seen = Seen()
        let client = try client(user: "ann") { request in
            seen.authorization = request.value(forHTTPHeaderField: "Authorization")
            return .answer(status: 207, headers: [:], body: Data(Self.listing.utf8))
        }
        _ = try await client.list()
        #expect(seen.authorization == "Basic " + Data("ann:pw".utf8).base64EncodedString())
    }

    @Test func aFolderNameWithASpaceIsAskedForEncoded() async throws {
        let seen = Seen()
        let client = try client { request in
            seen.path = request.url?.absoluteString
            return .answer(status: 207, headers: [:], body: Data(Self.listing.utf8))
        }
        _ = try await client.list("/dav/comics/Dr Strange")
        #expect(seen.path == "http://localhost:4450/dav/comics/Dr%20Strange")
    }

    @Test func aRejectedPasswordIsUnauthorizedAndAMissingFolderIsNotFound() async throws {
        let refused = try client { _ in .answer(status: 401, headers: [:], body: Data()) }
        await #expect(throws: WebDavError.unauthorized) { try await refused.list() }
        let forbidden = try client { _ in .answer(status: 403, headers: [:], body: Data()) }
        await #expect(throws: WebDavError.unauthorized) { try await forbidden.list() }
        let missing = try client { _ in .answer(status: 404, headers: [:], body: Data()) }
        await #expect(throws: WebDavError.notFound) { try await missing.list() }
    }

    @Test func anAnswerThatIsNotMultiStatusIsNotWebDav() async throws {
        let client = try client { _ in .answer(status: 200, headers: [:], body: Data("<html/>".utf8)) }
        await #expect(throws: WebDavError.notWebDav(status: 200)) { try await client.list() }
    }

    @Test func aRedirectOnTheSameOriginIsFollowedAndAnotherOriginIsNot() async throws {
        let follow = try client { request in
            request.url?.absoluteString.hasSuffix("/dav/comics") == true
                ? .answer(status: 301, headers: ["Location": "/dav/comics/"], body: Data())
                : .answer(status: 207, headers: [:], body: Data(Self.listing.utf8))
        }
        #expect(try await follow.list().count == 2)

        let away = try client { _ in
            .answer(status: 302, headers: ["Location": "http://elsewhere.example/dav/"], body: Data())
        }
        await #expect(throws: WebDavError.notWebDav(status: 302)) { try await away.list() }
    }

    @Test func anAnswerOverTheSizeCapIsRefused() async throws {
        let client = try client { _ in
            .answer(status: 207, headers: [:], body: Data(repeating: 0x20, count: 5 * 1024 * 1024))
        }
        await #expect(throws: WebDavError.hostile) { try await client.list() }
    }

    @Test func credentialsToAnOpenHostAreRefusedBeforeAnythingIsSent() async throws {
        let sent = Seen()
        let client = try client(address: "http://nas.example.com/dav", user: "ann") { _ in
            sent.method = "sent"
            return .answer(status: 207, headers: [:], body: Data())
        }
        await #expect(throws: WebDavError.clearTextCredentials) { try await client.list() }
        #expect(sent.method == nil)
    }

    @Test func noAnswerIsUnreachableAndNotAnError() async throws {
        let client = try client { _ in .fail }
        await #expect(throws: WebDavError.unreachable) { try await client.list() }
    }

    // MARK: - Fixtures

    private final class Seen: @unchecked Sendable {
        var method: String?
        var depth: String?
        var path: String?
        var authorization: String?
    }

    static func response(_ href: String, _ props: String, status: String = "HTTP/1.1 200 OK") -> String {
        "<d:response><d:href>\(href)</d:href><d:propstat><d:prop>\(props)</d:prop>"
            + "<d:status>\(status)</d:status></d:propstat></d:response>"
    }

    static func wrap(_ inner: String) -> String {
        #"<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">\#(inner)</d:multistatus>"#
    }

    static let listing = wrap(
        response("/dav/comics/", "<d:resourcetype><d:collection/></d:resourcetype>")
            + response("/dav/comics/Batman/", "<d:resourcetype><d:collection/></d:resourcetype>")
            + response("/dav/comics/Issue%201.cbz", "<d:resourcetype/><d:getcontentlength>1234</d:getcontentlength>")
    )
}

/// A transport that answers from a closure.
final class WebDavStub: URLProtocol {
    enum Answer {
        case answer(status: Int, headers: [String: String], body: Data)
        case fail
    }

    nonisolated(unsafe) static var answer: (@Sendable (URLRequest) -> Answer)?

    override static func canInit(with request: URLRequest) -> Bool { true }
    override static func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard case let .answer(status, headers, body)? = Self.answer?(request), let url = request.url,
              let response = HTTPURLResponse(
                  url: url, statusCode: status, httpVersion: "HTTP/1.1", headerFields: headers
              )
        else {
            client?.urlProtocol(self, didFailWithError: URLError(.cannotConnectToHost))
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: body)
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}
