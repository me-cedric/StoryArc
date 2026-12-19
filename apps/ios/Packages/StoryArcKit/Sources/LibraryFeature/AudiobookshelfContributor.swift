import Audiobookshelf
import Foundation
import StoryArcCore

/// What an Audiobookshelf server puts in the library.
///
/// A book is the publication. The first read is the first ``firstSlice`` books of the server's
/// book libraries, in the server's own order; the rest stays reachable through the server's
/// own browser. Android's `AudiobookshelfContributor` is its twin.
enum AudiobookshelfContributor {

    /// How many books the first read of a server takes, over all its libraries.
    static let firstSlice = 50

    static func slice(
        source: UUID, account: AudiobookshelfAccount, client: AudiobookshelfClient
    ) async throws -> SourceSlice {
        var found: [Publication] = []
        var holdsMore = false
        for library in try await client.libraries(account) {
            let room = firstSlice - found.count
            guard room > 0 else { holdsMore = true; break }
            // A library that cannot be read is skipped rather than failing the round.
            guard let page = try? await client.items(account, library: library.id, size: room) else { continue }
            found += page.results.map { publication(source: source, item: $0) }
            holdsMore = holdsMore || page.total > page.results.count
        }
        return SourceSlice(publications: found, holdsMore: holdsMore)
    }

    /// One book as a row in the library. No path: nothing is on disk, so the row needs its source.
    ///
    /// The identity is the one ``AudiobookshelfOpening`` gives the downloaded folder.
    static func publication(source: UUID, item: AbsItem) -> Publication {
        Publication(
            identity: PublicationIdentity(serverIdentifier: .init(sourceID: source, remoteID: "abs:\(item.id)")),
            format: .audioFolder,
            displayTitle: item.title,
            authors: item.author.map { [$0] } ?? [],
            origin: .authoritative,
            sourceID: source
        )
    }
}
