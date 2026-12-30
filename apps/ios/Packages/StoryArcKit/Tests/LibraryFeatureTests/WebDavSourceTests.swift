import Foundation
import Testing

@testable import LibraryFeature

import Catalogue
import StoryArcCore

/// A WebDAV folder as a network share: told apart from SMB by its locator, walked like one, and
/// grey when it does not answer. Android's `WebDavSourceTest` holds the same cases.
///
/// Its own stub, for the reason `WebDavTests` gives: `.serialized` orders tests inside a suite
/// and nothing between two that share a `URLProtocol`.
@Suite(.serialized)
struct WebDavSourceTests {
    private func source(_ locator: String, reference: String? = nil) -> Source {
        Source(displayName: "Comics", kind: .networkShare, credentialReference: reference, locator: locator)
    }

    @Test func anHttpLocatorIsAWebDavFolderAndNeverAnSmbShare() {
        let dav = source("http://localhost:4450/dav")
        #expect(WebDavPage(source: dav, secret: { _ in nil }) != nil)
        #expect(SmbPage(source: dav, credentials: nil) == nil)
        let smb = source("smb://nas/comics")
        #expect(WebDavPage(source: smb, secret: { _ in nil }) == nil)
        #expect(SmbPage(source: smb, credentials: nil) != nil)
    }

    @Test func theSecretIsReadTheWayTheRangedReaderReadsIt() throws {
        let signedIn = source("https://ann@nas.example.com/dav", reference: "ref")
        let stored = OpdsCredential.basic(user: "ann", password: "s3cret").stored
        let page = try #require(WebDavPage(source: signedIn, secret: { _ in stored }))
        #expect(page.address.password == "s3cret")
        #expect(page.address.username == "ann")
        #expect(page.address.credential == .basic(user: "ann", password: "s3cret"))
        #expect(WebDavPage(source: signedIn, secret: { _ in "not a credential" }) == nil)
        let gone = WebDavPage(source: signedIn, secret: { _ in nil })
        #expect(gone == nil, "a folder whose password is gone has no page")
    }

    @Test func theWalkFilesEachPublicationUnderItsOwnAddressAndSkipsWhatIsNotOne() async throws {
        let asked = Asked()
        DavFolderStub.answer = { request in
            let raw = request.url?.path(percentEncoded: false) ?? ""
            let path = raw.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            asked.paths.append(path)
            switch path {
            case "dav":
                return Self.multi(
                    Self.folder("/dav/Batman/"), Self.file("/dav/Notes.txt", 5), Self.file("/dav/Issue%201.cbz", 1234)
                )
            case "dav/Batman": return Self.multi(Self.file("/dav/Batman/Batman%20002.cbz", 99))
            default: return (404, "")
            }
        }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [DavFolderStub.self]
        let id = UUID()
        let page = try #require(WebDavPage(source: source("http://localhost:4450/dav"), secret: { _ in nil }))
        let walked = try await page.walk(source: id, pins: CertificatePins(), configuration: configuration)

        let rows = walked.slice.publications
        #expect(
            Set(rows.map(\.identity.normalizedPath))
                == ["http://localhost:4450/dav/Issue%201.cbz", "http://localhost:4450/dav/Batman/Batman%20002.cbz"]
        )
        #expect(rows.allSatisfy { $0.sourceID == id })
        #expect(rows.first { $0.displayTitle == "Issue 1" }?.fileSize == 1234)
        #expect(walked.queue.isEmpty)
        #expect(asked.paths == ["dav", "dav/Batman"])
    }

    @Test func onlyARefusedPasswordAsksTheReaderToAct() {
        let moment = Date(timeIntervalSince1970: 1_000)
        #expect(
            WebDavSourceState.of(WebDavError.unauthorized, at: moment, unauthorizedReason: "refused")
                == .unauthorized(reason: "refused")
        )
        for error in [WebDavError.unreachable, .notFound, .notWebDav(status: 200), .hostile] {
            let state = WebDavSourceState.of(error, at: moment, unauthorizedReason: "refused")
            #expect(state == .unreachable(since: moment))
        }
    }

    private final class Asked: @unchecked Sendable {
        var paths: [String] = []
    }

    private static func multi(_ parts: String...) -> (Int, String) {
        (207, #"<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">\#(parts.joined())</d:multistatus>"#)
    }

    private static func folder(_ href: String) -> String {
        "<d:response><d:href>\(href)</d:href><d:propstat><d:prop>"
            + "<d:resourcetype><d:collection/></d:resourcetype></d:prop>"
            + "<d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
    }

    private static func file(_ href: String, _ length: Int) -> String {
        "<d:response><d:href>\(href)</d:href><d:propstat><d:prop><d:resourcetype/>"
            + "<d:getcontentlength>\(length)</d:getcontentlength>"
            + "</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
    }
}

/// A transport that answers a PROPFIND from a closure.
final class DavFolderStub: URLProtocol {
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

/// What the folder browser draws: folders first, then publications, and nothing else.
struct WebDavBrowsingTests {
    @Test func foldersComeFirstAndOnlyPublicationsAreFiles() throws {
        let address = try #require(WebDavAddress.parse("https://nas.example.com/dav"))
        let id = UUID()
        let entries = [
            WebDavEntry(name: "Issue 10.cbz", path: "/dav/Issue 10.cbz", isDirectory: false, length: 5),
            WebDavEntry(name: "Notes.txt", path: "/dav/Notes.txt", isDirectory: false, length: 1),
            WebDavEntry(name: "Batman", path: "/dav/Batman", isDirectory: true, length: 0),
            WebDavEntry(name: "Issue 2.cbz", path: "/dav/Issue 2.cbz", isDirectory: false, length: 7),
        ]
        let rows = WebDavBrowsing.rows(entries, source: id, address: address, folder: "/dav")
        #expect(rows.map(\.id) == ["/dav/Batman", "/dav/Issue 2.cbz", "/dav/Issue 10.cbz"])
        guard case let .publication(_, publication, url) = rows[1] else { Issue.record("not a publication"); return }
        #expect(url.absoluteString == "https://nas.example.com/dav/Issue%202.cbz")
        #expect(publication.identity.normalizedPath == url.absoluteString)
        #expect(publication.sourceID == id)
    }
}
