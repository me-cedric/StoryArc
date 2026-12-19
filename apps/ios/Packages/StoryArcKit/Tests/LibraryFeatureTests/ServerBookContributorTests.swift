import Audiobookshelf
import Foundation
import Komga
import StoryArcCore
import Testing

@testable import LibraryFeature

/// What a Komga or an Audiobookshelf server puts in the library.
///
/// `library-browsing` asks for "publications from every configured source", and `sources`
/// says a configured server is not a place to go. These two kinds were left out of
/// ``ServerLibrary`` and so showed "0 titles" for ever. Android's `ServerBookContributorTest`
/// makes the same claims.
@Suite("Komga and Audiobookshelf rows")
struct ServerBookContributorTests {

    private let source = UUID()

    @Test("A Komga book is a library row with a server identity and no path")
    func komgaRows() async throws {
        let host = "\(UUID().uuidString.lowercased()).example"
        let configuration = PathStub.session(host: host, answers: [
            "/api/v1/series": #"""
            {"content":[{"id":"S1","libraryId":"L1","name":"saga","metadata":{"title":"Saga"}}],
             "number":0,"last":true,"totalElements":1}
            """#,
            "/api/v1/series/S1/books": #"""
            {"content":[{"id":"B1","seriesId":"S1","name":"Saga 1","number":1,
              "media":{"status":"READY","mediaType":"application/zip","pagesCount":32},
              "metadata":{"title":"Chapter One","number":"1"}},
             {"id":"B2","seriesId":"S1","name":"Broken","media":{"status":"ERROR"}}],
             "number":0,"last":true,"totalElements":2}
            """#,
        ])
        let address = try #require(KomgaAddress.from(base: "https://\(host)", secret: "key"))

        let slice = try await KomgaContributor.slice(
            source: source, client: KomgaClient(address: address, configuration: configuration)
        )

        let row = try #require(slice.publications.first)
        #expect(slice.publications.count == 1)
        #expect(row.identity.serverIdentifier?.sourceID == source)
        #expect(row.identity.serverIdentifier?.remoteID == "book:B1")
        #expect(row.identity.normalizedPath == nil)
        #expect(row.displayTitle == "Chapter One")
        #expect(row.series == "Saga")
        #expect(row.pageCount == 32)
        #expect(row.sourceID == source)
        #expect(!slice.holdsMore)
    }

    @Test("A Komga server with more series than the first read takes says so")
    func komgaHoldsMore() async throws {
        let host = "\(UUID().uuidString.lowercased()).example"
        let configuration = PathStub.session(host: host, answers: [
            "/api/v1/series": #"{"content":[],"number":0,"last":false,"totalElements":400}"#
        ])
        let address = try #require(KomgaAddress.from(base: "https://\(host)", secret: "key"))

        let slice = try await KomgaContributor.slice(
            source: source, client: KomgaClient(address: address, configuration: configuration)
        )

        #expect(slice.holdsMore)
    }

    @Test("An Audiobookshelf book is a library row with a server identity and no path")
    func audiobookshelfRows() async throws {
        let host = "\(UUID().uuidString.lowercased()).example"
        let configuration = PathStub.session(host: host, answers: [
            "/api/libraries": AbsFixtures.libraries,
            "/api/libraries/lib_1/items": AbsFixtures.items,
        ])
        let account = AudiobookshelfAccount(
            address: try #require(URL(string: "https://\(host)")), user: "root", token: "tok"
        )

        let slice = try await AudiobookshelfContributor.slice(
            source: source, account: account, client: AudiobookshelfClient(configuration: configuration)
        )

        let row = try #require(slice.publications.first)
        #expect(slice.publications.count == 1)
        #expect(row.identity.serverIdentifier?.sourceID == source)
        #expect(row.identity.serverIdentifier?.remoteID == "abs:li_1")
        #expect(row.identity.normalizedPath == nil)
        #expect(row.displayTitle == "Wizards First Rule")
        #expect(row.authors == ["Terry Goodkind"])
        #expect(row.format.isAudio)
        #expect(row.sourceID == source)
        #expect(!slice.holdsMore)
    }
}

/// Recorded JSON by path, per host, so two suites cannot read each other's answers.
final class PathStub: URLProtocol {
    private static let lock = NSLock()
    nonisolated(unsafe) private static var answers: [String: [String: String]] = [:]

    static func session(host: String, answers table: [String: String]) -> URLSessionConfiguration {
        lock.withLock { answers[host] = table }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [PathStub.self]
        return configuration
    }

    override static func canInit(with request: URLRequest) -> Bool { true }
    override static func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let host = request.url?.host() ?? ""
        let path = request.url?.path() ?? ""
        let body = Self.lock.withLock { Self.answers[host]?[path] }
        guard let url = request.url,
              let response = HTTPURLResponse(
                  url: url, statusCode: body == nil ? 404 : 200, httpVersion: "HTTP/1.1",
                  headerFields: ["Content-Type": "application/json"]
              )
        else { return client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse)) ?? () }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data((body ?? "").utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}

/// The same recorded answers `AudiobookshelfTests` reads, trimmed to what a listing needs.
enum AbsFixtures {
    // swiftlint:disable:next line_length
    static let libraries = #"{"libraries":[{"id":"lib_1","name":"Books","mediaType":"book"},{"id":"lib_2","name":"Shows","mediaType":"podcast"}]}"#
    // swiftlint:disable:next line_length
    static let items = #"{"results":[{"id":"li_1","media":{"metadata":{"title":"Wizards First Rule","authorName":"Terry Goodkind"},"duration":12000.9}}],"total":1,"limit":50,"page":0}"#
}
