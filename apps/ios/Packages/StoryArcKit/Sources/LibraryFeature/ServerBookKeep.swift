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
    /// Puts a book the keep just fetched into the row it came from, so the page and the shelf see
    /// it at once. The row keeps its key; it learns where its bytes are.
    func adoptKept(_ publication: Publication, at file: URL) {
        adopt(publication, from: publication.sourceID)
        if let row = publications.first(where: { $0.identity.matches(publication.identity) }) {
            locations[row.id] = file
        }
        rebuild()
    }

    /// Fetches a book the library has only listed, and keeps it. Returns the id its undo takes
    /// back, or nil when the server did not hand it over. A failure is left as a failed record
    /// in the queue, which is what the publication page reads its sentence from.
    func keepServerBook(
        _ publication: Publication,
        queue: DownloadQueue,
        credentials: CredentialStore? = CredentialStore(),
        komga: KomgaClient? = nil
    ) async -> Download.ID? {
        guard let route = ServerBookRoute(publication, in: registry, credentials: credentials) else { return nil }
        switch route {
        case let .komga(address, bookID, _):
            return await keepKomga(publication, address, bookID, queue, komga)
        case let .audiobookshelf(account, itemID, sourceID):
            return await keepAudiobookshelf(publication, account, itemID, sourceID, queue)
        }
    }

    private func keepKomga(
        _ publication: Publication, _ address: KomgaAddress, _ bookID: String,
        _ queue: DownloadQueue, _ komga: KomgaClient?
    ) async -> Download.ID? {
        guard let sourceID = publication.identity.serverIdentifier?.sourceID else { return nil }
        let id = KomgaOpening.downloadID(bookID, on: sourceID)
        let book: KomgaBook
        do {
            book = try await (komga ?? KomgaClient(address: address)).book(id: bookID)
        } catch {
            fail(id, publication, address.fileURL(bookId: bookID), queue, Self.reason(error))
            return nil
        }
        let opening = KomgaOpening(
            address: address, sourceID: sourceID, store: KomgaProgressStore(), progress: progressStore
        )
        switch await opening.fetch(book, series: publication.series ?? "", queue: queue) {
        case let .opened(kept, file): adoptKept(kept, at: file)
        case .notSent: return nil // the queue has recorded why
        case .unreadable:
            queue.fail(id, reason: .unreadable, retryable: false)
            return nil
        }
        return id
    }

    private func keepAudiobookshelf(
        _ publication: Publication, _ account: AudiobookshelfAccount, _ itemID: String, _ sourceID: UUID,
        _ queue: DownloadQueue
    ) async -> Download.ID? {
        let item: AbsItem
        do {
            item = try await AudiobookshelfClient().item(account, id: itemID)
        } catch {
            fail(publication.id, publication, account.address, queue, Self.reason(error))
            return nil
        }
        switch await AudiobookshelfOpening(account: account, sourceID: sourceID).fetch(item, queue: queue) {
        case let .opened(kept, folder): adoptKept(kept, at: folder)
        case .notSent:
            fail(publication.id, publication, account.address, queue, .unreachable)
            return nil
        case .unreadable:
            fail(publication.id, publication, account.address, queue, .unreadable)
            return nil
        }
        return publication.id
    }

    /// Leaves a failed record under `id`, so the page says why the tap did nothing.
    private func fail(
        _ id: Download.ID, _ publication: Publication, _ remote: URL?, _ queue: DownloadQueue,
        _ reason: DownloadFailure
    ) {
        guard let remote else { return }
        queue.record(Download(
            id: id, sourceID: publication.sourceID, title: publication.displayTitle, remote: remote, mediaType: ""
        ))
        queue.fail(id, reason: reason, retryable: false)
    }

    private static func reason(_ error: any Error) -> DownloadFailure {
        switch error {
        case KomgaError.routeMissing, AbsError.notFound: .http(404)
        case let KomgaError.http(status): .http(status)
        case KomgaError.unauthorized, AbsError.refused: .unauthorized
        default: CatalogueMessages.reaching(error)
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
