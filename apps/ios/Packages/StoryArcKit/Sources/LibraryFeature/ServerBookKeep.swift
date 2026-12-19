import Audiobookshelf
import CoreGraphics
import Foundation
import Komga
import Persistence
import StoryArcCore

/// Where a library row of a Komga or an Audiobookshelf server leads: the server's own book,
/// through the page its source builds. Nil for any other row, or when the secret is gone.
///
/// `ServerBookRoute` is what lets the library open such a row. It has no file, so the reader
/// keeps it, and the keep goes through the same steps the server's own browser takes: the
/// download queue for Komga, the gathered folder for Audiobookshelf.
enum ServerBookRoute {
    case komga(address: KomgaAddress, bookID: String, sourceID: UUID)
    case audiobookshelf(account: AudiobookshelfAccount, itemID: String, sourceID: UUID)

    init?(_ publication: Publication, in registry: SourceRegistry, credentials: CredentialStore? = CredentialStore()) {
        guard let server = publication.identity.serverIdentifier, let source = registry[server.sourceID]
        else { return nil }
        let remote = server.remoteID
        if remote.hasPrefix("book:"), let page = KomgaSourcePage(source: source, credentials: credentials) {
            self = .komga(address: page.address, bookID: String(remote.dropFirst(5)), sourceID: source.id)
        } else if remote.hasPrefix("abs:"),
                  let page = AudiobookshelfSourcePage(source: source, credentials: credentials) {
            self = .audiobookshelf(account: page.account, itemID: String(remote.dropFirst(4)), sourceID: source.id)
        } else {
            return nil
        }
    }
}

extension LibraryModel {
    /// Fetches a book the library has only listed, and keeps it. Returns the id its undo takes
    /// back, or nil when the server did not hand it over.
    func keepServerBook(_ publication: Publication, queue: DownloadQueue) async -> Download.ID? {
        guard let route = ServerBookRoute(publication, in: registry) else { return nil }
        switch route {
        case let .komga(address, bookID, sourceID):
            guard let book = try? await KomgaClient(address: address).book(id: bookID) else { return nil }
            let opening = KomgaOpening(
                address: address, sourceID: sourceID, store: KomgaProgressStore(), progress: progressStore
            )
            guard case .opened = await opening.fetch(book, series: publication.series ?? "", queue: queue)
            else { return nil }
            return KomgaOpening.downloadID(bookID, on: sourceID)
        case let .audiobookshelf(account, itemID, sourceID):
            guard let item = try? await AudiobookshelfClient().item(account, id: itemID) else { return nil }
            guard case .opened = await AudiobookshelfOpening(account: account, sourceID: sourceID)
                .fetch(item, queue: queue)
            else { return nil }
            return publication.id
        }
    }

    /// A Komga or Audiobookshelf row's artwork, fetched through its server and cached by
    /// server and book, as ``kavitaCover(for:maxPixelSize:client:credentials:)`` is.
    func serverBookCover(for publication: Publication, maxPixelSize: Int) async -> CGImage? {
        guard let route = ServerBookRoute(publication, in: registry) else { return nil }
        switch route {
        case let .komga(address, bookID, _):
            return await serverCover(for: "srv:\(publication.id)", maxPixelSize: maxPixelSize) {
                try await KomgaClient(address: address).bookCover(id: bookID)
            }
        case let .audiobookshelf(account, itemID, _):
            return await serverCover(for: "srv:\(publication.id)", maxPixelSize: maxPixelSize) {
                try await AudiobookshelfClient().cover(account, id: itemID)
            }
        }
    }
}
