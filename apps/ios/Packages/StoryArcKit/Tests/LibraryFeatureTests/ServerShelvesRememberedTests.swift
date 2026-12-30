import Foundation
import Testing

@testable import Kavita
@testable import LibraryFeature
@testable import StoryArcCore

/// `collections-and-reading-lists`: a server's shelves reach Home without opening Shelves first.
///
/// Every read of a Kavita source writes that source's shelves down, one source and one kind at
/// a time. Case for case with Android's `ServerShelvesRememberedTest`.
@Suite("Server shelves remembered on each read")
struct ServerShelvesRememberedTests {
    private let sourceA = UUID()
    private let sourceB = UUID()

    private func page(_ id: UUID) -> KavitaPage {
        KavitaPage(
            id: id.uuidString,
            title: "Kavita",
            address: KavitaAddress(base: URL(string: "http://localhost")!, apiKey: "key")
        )
    }

    private func shelf(_ source: UUID, _ id: Int, _ title: String, list: Bool) -> ServerShelf {
        ServerShelf(server: page(source), id: id, title: title, isList: list)
    }

    private func titles(_ shelves: [RememberedShelf], _ source: UUID, _ kind: RememberedShelfKind) -> [String] {
        shelves.filter { $0.sourceID == source && $0.kind == kind }.map(\.title).sorted()
    }

    @Test("A read that returns collections and lists writes them")
    func writes() {
        let written = HomeShelfIndex.remembering(
            source: sourceA,
            collections: [shelf(sourceA, 1, "Image", list: false)],
            lists: [shelf(sourceA, 2, "Crisis", list: true)],
            previous: []
        )
        #expect(titles(written, sourceA, .collection) == ["Image"])
        #expect(titles(written, sourceA, .readingList) == ["Crisis"])
    }

    @Test("A later read replaces what the earlier one wrote")
    func replaces() {
        let first = HomeShelfIndex.remembering(
            source: sourceA, collections: [shelf(sourceA, 1, "Old", list: false)],
            lists: [shelf(sourceA, 2, "Gone", list: true)], previous: []
        )
        let second = HomeShelfIndex.remembering(
            source: sourceA, collections: [shelf(sourceA, 3, "New", list: false)],
            lists: [shelf(sourceA, 4, "Fresh", list: true)], previous: first
        )
        #expect(titles(second, sourceA, .collection) == ["New"])
        #expect(titles(second, sourceA, .readingList) == ["Fresh"])
    }

    @Test("A request that did not answer keeps what was remembered for that kind")
    func keepsWhenSilent() {
        let first = HomeShelfIndex.remembering(
            source: sourceA, collections: [shelf(sourceA, 1, "Image", list: false)],
            lists: [shelf(sourceA, 2, "Crisis", list: true)], previous: []
        )
        let second = HomeShelfIndex.remembering(
            source: sourceA, collections: nil, lists: [shelf(sourceA, 5, "Event", list: true)], previous: first
        )
        #expect(titles(second, sourceA, .collection) == ["Image"])
        #expect(titles(second, sourceA, .readingList) == ["Event"])
        #expect(HomeShelfIndex.remembering(source: sourceA, collections: nil, lists: nil, previous: first) == first)
    }

    @Test("An answer with none empties that server's shelves only")
    func emptiesOneServer() {
        let first = HomeShelfIndex.remembering(
            source: sourceA, collections: [shelf(sourceA, 1, "Image", list: false)], lists: [], previous: []
        ) + HomeShelfIndex.remembering(
            source: sourceB, collections: [shelf(sourceB, 1, "Other", list: false)], lists: [], previous: []
        )
        let second = HomeShelfIndex.remembering(source: sourceA, collections: [], lists: [], previous: first)
        #expect(titles(second, sourceA, .collection).isEmpty)
        #expect(titles(second, sourceB, .collection) == ["Other"])
    }

    @Test("A server that answered with no shelves leaves Home with no shelf heading")
    func noShelvesNoHeading() {
        let remembered = HomeShelfIndex.remembering(
            source: sourceA, collections: [], lists: [], previous: []
        )
        let listing = HomeShelfIndex.assemble(
            shelves: Shelves(),
            publications: [],
            remembered: remembered,
            openableSources: [sourceA: "Kavita"]
        )
        #expect(listing.isEmpty)
        // Each heading is drawn only for a half that holds something.
        let home = LibraryFeatureSource.code(of: "Sources/LibraryFeature/HomeScreen.swift")
        #expect(home.contains("if !listing.collections.isEmpty"))
        #expect(home.contains("if !listing.lists.isEmpty"))
    }

    @Test("A shelf that is still there keeps the count its home card cached")
    func keepsCount() throws {
        let cached = HomeShelfIndex.remembering(
            source: sourceA, collections: [shelf(sourceA, 1, "Image", list: false)], lists: [], previous: []
        ).map { $0.counted(12, finished: nil) }
        let again = HomeShelfIndex.remembering(
            source: sourceA, collections: [shelf(sourceA, 1, "Image", list: false)], lists: [], previous: cached
        )
        #expect(try #require(again.first).count == 12)
    }

    /// A client whose server answers the two shelf requests with the given bodies.
    private func client(host: String, collections: (Int, String), lists: (Int, String)) throws -> KavitaClient {
        let base = try #require(URL(string: "http://\(host)"))
        let address = KavitaAddress(base: base, apiKey: "key")
        return KavitaClient(address: address, configuration: EntryStub.session(host: host) { request in
            let path = request.url?.path() ?? ""
            if path.hasSuffix("Plugin/authenticate") { return (200, Data(#"{"username":"ada","token":"t"}"#.utf8)) }
            if path.hasSuffix("ReadingList/lists") { return (lists.0, Data(lists.1.utf8)) }
            return (collections.0, Data(collections.1.utf8))
        })
    }

    private func defaults() throws -> UserDefaults {
        try #require(UserDefaults(suiteName: UUID().uuidString))
    }

    @Test("A Kavita read writes what the server answered, to the record Home reads")
    func readWritesTheRecord() async throws {
        let source = Source(id: sourceA, displayName: "Attic", kind: .kavitaServer, locator: "http://shelves.test")
        let store = try defaults()
        await ServerLibrary.rememberShelves(
            of: source,
            page: page(sourceA),
            client: try client(
                host: "shelves.test",
                collections: (200, #"[{"id":1,"title":"Image"}]"#),
                lists: (200, #"[{"id":2,"title":"Crisis"}]"#)
            ),
            defaults: store
        )
        let written = RememberedShelf.shelves(stored: store.string(forKey: RememberedShelf.storageKey) ?? "")
        #expect(titles(written, sourceA, .collection) == ["Image"])
        #expect(titles(written, sourceA, .readingList) == ["Crisis"])
    }

    @Test("A server that answers neither request leaves the record alone")
    func silentServerWritesNothing() async throws {
        let source = Source(id: sourceB, displayName: "Attic", kind: .kavitaServer, locator: "http://silent.test")
        let store = try defaults()
        store.set("keep-me", forKey: RememberedShelf.storageKey)
        await ServerLibrary.rememberShelves(
            of: source,
            page: page(sourceB),
            client: try client(host: "silent.test", collections: (500, ""), lists: (500, "")),
            defaults: store
        )
        #expect(store.string(forKey: RememberedShelf.storageKey) == "keep-me")
    }
}
