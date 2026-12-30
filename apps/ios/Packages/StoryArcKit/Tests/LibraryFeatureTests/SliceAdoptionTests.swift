import Foundation
import Kavita
@testable import LibraryFeature
import StoryArcCore
import Testing

@Suite("A server's shelf grows while its read runs, ten series at a time")
struct SliceAdoptionTests {

    private final class Told: @unchecked Sendable {
        private let lock = NSLock()
        private var all: [[Int]] = []
        var value: [[Int]] { lock.withLock { all } }
        func add(_ rows: Int, _ done: Int, _ total: Int) { lock.withLock { all.append([rows, done, total]) } }
    }

    private func client(series count: Int) throws -> KavitaClient {
        let host = "\(UUID().uuidString).slices.test"
        let configuration = EntryStub.session(host: host) { request in
            let path = request.url?.path() ?? ""
            let query = request.url?.query() ?? ""
            if path.hasSuffix("Plugin/authenticate") {
                return (200, Data(#"{"username":"ada","token":"t"}"#.utf8))
            }
            if path.hasSuffix("Series/recently-added-v2") {
                let list = (1...count).map { #"{"id": \#($0), "name": "S\#($0)", "libraryId": 7}"# }
                return (200, Data("[\(list.joined(separator: ","))]".utf8))
            }
            if path.hasSuffix("Series/volumes") {
                let id = query.split(separator: "=").last.map(String.init) ?? "0"
                let chapter = #"{"id": \#(id), "number": "1", "pages": 22}"#
                let volumes = #"[{"id": \#(id), "number": 1, "chapters": [\#(chapter)]}]"#
                return (200, Data(volumes.utf8))
            }
            return (404, Data())
        }
        let address = KavitaAddress(base: try #require(URL(string: "http://\(host)")), apiKey: "key")
        return KavitaClient(address: address, configuration: configuration)
    }

    @Test("The shelf is told after every ten series, before the read ends")
    func toldEveryTen() async throws {
        let told = Told()
        let page = try await KavitaContributor.page(
            source: UUID(), client: try client(series: 25), page: 1, onSlice: { rows, done, total in
                told.add(rows.count, done, total)
            }
        )

        #expect(told.value == [[10, 10, 25], [10, 20, 25], [5, 25, 25]])
        #expect(page.slice.publications.count == 25)
    }

    @Test("The library adopts each slice and the read reports it")
    func wired() {
        let model = LibraryFeatureSource.code(of: "Sources/LibraryFeature/ServerLibrary.swift")
        let slices = LibraryFeatureSource.code(of: "Sources/LibraryFeature/ServerSlices.swift")

        #expect(model.contains("adoptSlice(of: source"))
        #expect(slices.contains("progress: .count(done: done, of: total)"))
    }

    @MainActor
    @Test("The shelf's order is its sort, not the order the slices arrived in")
    func orderIsTheShelfsSort() {
        let source = Source(id: UUID(), displayName: "Attic", kind: .kavitaServer)
        let model = LibraryModel()
        model.registry = SourceRegistry(sources: [source])
        func row(_ title: String) -> Publication {
            Publication(
                identity: PublicationIdentity(
                    serverIdentifier: .init(sourceID: source.id, remoteID: "chapter:\(title)"), normalizedPath: nil
                ),
                format: .cbz, displayTitle: title, origin: .authoritative
            )
        }

        model.adoptSlice(of: source, rows: [row("Zephyr"), row("Mango")], done: 10, total: 20)
        #expect(model.visible.count == 2)
        model.adoptSlice(of: source, rows: [row("Atlas")], done: 20, total: 20)

        #expect(model.visible.map(\.displayTitle) == ["Atlas", "Mango", "Zephyr"])
    }
}
