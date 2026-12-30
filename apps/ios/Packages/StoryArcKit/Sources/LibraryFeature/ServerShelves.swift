import Foundation
import Kavita
internal import Persistence
internal import StoryArcCore

extension ServerLibrary {
    /// Writes this server's collections and reading lists down, so Home can show them without the
    /// reader opening Shelves first.
    ///
    /// `home-screen` forbids Home from asking a server, so a server's shelf reaches it only as a
    /// ``RememberedShelf``. This read is already talking to the server, and the two extra
    /// requests cost one round trip each. A request that fails did not answer, and
    /// ``HomeShelfIndex/remembering(source:collections:lists:previous:)`` keeps what was
    /// remembered for it. Android's `ServerLibrary.rememberShelves` is the twin.
    static func rememberShelves(
        of source: Source,
        page: KavitaPage,
        client: KavitaClient,
        defaults: UserDefaults = .standard
    ) async {
        let collections = (try? await client.collections())?.map {
            ServerShelf(server: page, id: $0.id, title: $0.title, isList: false, chosenCover: $0.coverImageLocked)
        }
        let lists = (try? await client.readingLists())?.map {
            ServerShelf(server: page, id: $0.id, title: $0.title, isList: true, chosenCover: $0.coverImageLocked)
        }
        guard collections != nil || lists != nil else { return }
        let previous = RememberedShelf.shelves(stored: defaults.string(forKey: RememberedShelf.storageKey) ?? "")
        defaults.set(
            RememberedShelf.stored(
                HomeShelfIndex.remembering(
                    source: source.id, collections: collections, lists: lists, previous: previous
                )
            ),
            forKey: RememberedShelf.storageKey
        )
    }
}
