import Audiobookshelf
import Foundation
import Komga
import Smb
import StoryArcCore
import Testing

@testable import LibraryFeature

/// A server that answers every request with a refusal has failed; it has not got an empty library
/// (task 2.7). The source-read job and the retry schedule only see a failure that reaches
/// ``ServerLibrary/read(sources:credentials:progress:activity:sink:)``, so a contributor must not
/// turn it into an empty slice. Android's `ServerReadFailureTest` is the twin.
@Suite("A server that refuses everything has failed")
struct ServerReadFailureTests {

    private let source = UUID()
    private struct Refused: Error {}

    private func komga(_ answers: [String: String]) throws -> KomgaClient {
        let host = "\(UUID().uuidString.lowercased()).example"
        let configuration = PathStub.session(host: host, answers: answers)
        let address = try #require(KomgaAddress.from(base: "https://\(host)", secret: "key"))
        return KomgaClient(address: address, configuration: configuration)
    }

    private static let twoSeries = #"""
    {"content":[{"id":"S1","libraryId":"L1","name":"a","metadata":{"title":"A"}},
                {"id":"S2","libraryId":"L1","name":"b","metadata":{"title":"B"}}],
     "number":0,"last":true,"totalElements":2}
    """#

    @Test("A Komga server that refuses every series fails the read")
    func komgaRefusesAll() async throws {
        let client = try komga(["/api/v1/series": Self.twoSeries])

        await #expect(throws: (any Error).self) {
            _ = try await KomgaContributor.slice(source: source, client: client)
        }
    }

    @Test("A Komga series that fails beside one that answers is skipped, not fatal")
    func komgaSkipsOne() async throws {
        let client = try komga([
            "/api/v1/series": Self.twoSeries,
            "/api/v1/series/S1/books": #"""
            {"content":[{"id":"B1","seriesId":"S1","name":"A 1","number":1,
              "media":{"status":"READY","mediaType":"application/zip","pagesCount":8},
              "metadata":{"title":"One","number":"1"}}],"number":0,"last":true,"totalElements":1}
            """#,
        ])

        let slice = try await KomgaContributor.slice(source: source, client: client)

        #expect(slice.publications.count == 1)
    }

    @Test("An Audiobookshelf server that refuses every library fails the read")
    func audiobookshelfRefusesAll() async throws {
        let host = "\(UUID().uuidString.lowercased()).example"
        let configuration = PathStub.session(host: host, answers: ["/api/libraries": AbsFixtures.libraries])
        let account = AudiobookshelfAccount(
            address: try #require(URL(string: "https://\(host)")), user: "root", token: "tok"
        )
        let client = AudiobookshelfClient(configuration: configuration)

        await #expect(throws: (any Error).self) {
            _ = try await AudiobookshelfContributor.slice(source: source, account: account, client: client)
        }
    }

    @Test("A share whose first listing refuses fails the read")
    func shareRefusesFirstListing() async {
        let address = SmbAddress(host: "nas.local", share: "Comics")

        await #expect(throws: Refused.self) {
            _ = try await SmbContributor.page(
                source: source, address: address, queue: [address.path], list: { _ in throw Refused() }
            )
        }
    }

    @Test("A share folder that fails beside one that answers is skipped, not fatal")
    func shareSkipsOneFolder() async throws {
        let address = SmbAddress(host: "nas.local", share: "Comics")

        let page = try await SmbContributor.page(
            source: source, address: address, queue: ["a", "b"],
            list: { path in
                if path == "a" { throw Refused() }
                return []
            }
        )

        #expect(page.slice.publications.isEmpty)
    }

    @Test("The library records the failure instead of an empty answer")
    func recorded() {
        let library = LibraryFeatureSource.code(of: "Sources/LibraryFeature/ServerLibrary.swift")

        #expect(library.components(separatedBy: "reading.failed[source.id] = SourceReadFailure(error)").count >= 5)
    }
}
