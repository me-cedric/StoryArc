import Foundation
import Testing

@testable import LibraryFeature
@testable import StoryArcCore

/// `kavita-server` asks that a search within a server can go to the server. Komga and
/// Audiobookshelf servers are browsed the same way, so the offer names them too.
/// Android's `ServerSearchOfferTest` makes the same claims.
@Suite("Server search offer")
struct ServerSearchOfferTests {

    private func offer(_ kind: SourceKind, search: String = "saga") -> Source? {
        let source = Source(displayName: "Home", kind: kind)
        let query = LibraryQuery(search: search, scope: .source(source.id))
        return KavitaServerSearchOffer.server(registry: SourceRegistry(sources: [source]), query: query)
    }

    @Test("Each kind of server is offered, with a term typed")
    func offered() {
        #expect(offer(.kavitaServer)?.kind == .kavitaServer)
        #expect(offer(.komgaServer)?.kind == .komgaServer)
        #expect(offer(.audiobookshelfServer)?.kind == .audiobookshelfServer)
    }

    @Test("A folder, a share and a catalogue are not")
    func notOffered() {
        #expect(offer(.localFolder) == nil)
        #expect(offer(.networkShare) == nil)
        #expect(offer(.opdsCatalog) == nil)
    }

    @Test("Nothing is offered until a term is typed")
    func needsATerm() {
        #expect(offer(.komgaServer, search: "  ") == nil)
    }
}
