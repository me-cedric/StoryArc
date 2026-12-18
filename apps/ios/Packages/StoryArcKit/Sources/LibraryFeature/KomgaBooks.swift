internal import Foundation

internal import Komga

/// What the series screen decides from the books Komga lists, without a view.
enum KomgaBooks {
    enum ReadState: Equatable {
        case unread
        case inProgress(page: Int)
        case read
    }

    static func state(of book: KomgaBook) -> ReadState {
        guard let progress = book.readProgress else { return .unread }
        if progress.completed { return .read }
        return progress.page > 0 ? .inProgress(page: progress.page) : .unread
    }

    /// The book Continue opens: the first one that is not read, in the server's order. Nil when
    /// every loaded book is read.
    static func continueTarget(in books: [KomgaBook]) -> KomgaBook? {
        books.first { state(of: $0) != .read && $0.isServable }
    }
}

internal import Formats
internal import Persistence
internal import StoryArcCore

/// Opening and keeping a Komga book. Both go through the app's one download queue, so a book
/// has a row in the downloads view, pause, resume and retry, and a kept book is a download like
/// any other. Android's `KomgaKeep` does the same steps.
struct KomgaOpening {
    /// What one try ended as.
    enum Result {
        case opened(Publication, URL)
        /// The server did not hand the file over: unreachable, refused or unwell.
        case notSent
        /// The file arrived and StoryArc cannot read it.
        case unreadable

        func reason(server: String) -> String? {
            switch self {
            case .opened: nil
            case .notSent:
                String(localized: "kavita.open.notSent \(server)", bundle: .module.inChosenLanguage, locale: .storyArc)
            case .unreadable:
                String(
                    localized: "kavita.open.unreadable \(server)", bundle: .module.inChosenLanguage, locale: .storyArc
                )
            }
        }
    }

    let address: KomgaAddress
    let sourceID: UUID
    let store: KomgaProgressStore
    let progress: ProgressStore?

    /// The record's own id: what the *source* calls the book.
    static func downloadID(_ bookId: String, on sourceID: UUID) -> String {
        "komga:\(sourceID.uuidString):\(bookId)"
    }

    /// Queues the book, waits for its file, indexes it where it landed and files the origin.
    ///
    /// Nil file means the queue has recorded the reason already. The origin note is what lets
    /// the position get home when the reader, which knows nothing about servers, closes.
    @MainActor
    func fetch(_ book: KomgaBook, series: String, queue: DownloadQueue = .shared()) async -> Result {
        guard let remote = address.fileURL(bookId: book.id),
              let file = await queue.fetchChapter(
                  id: Self.downloadID(book.id, on: sourceID),
                  title: book.title,
                  from: remote,
                  sourceID: sourceID,
                  credential: address.credential,
                  seriesHint: series
              )
        else { return .notSent }
        guard var publication = try? await PublicationIndexer.index(fileAt: file, catalogueSeries: series)
        else { return .unreadable }

        publication.sourceID = sourceID
        let origin = KomgaOrigin(sourceId: sourceID.uuidString, bookId: book.id, pages: book.media.pagesCount)
        publication.identity = publication.identity.recordingServer(origin.serverIdentifier)
        store.remember(origin, for: publication.id)
        await seed(publication, from: book)
        return .opened(publication, file)
    }

    /// Writes down what the server already reports, for a book this device has never opened, so
    /// that closing it does not report page one back and move the server behind.
    private func seed(_ publication: Publication, from book: KomgaBook) async {
        guard let progress, let server = book.readProgress, !server.completed else { return }
        let existing = try? await progress.progress(for: publication.identity)
        guard let position = KomgaExchange.openSeed(
            page: server.page, of: book.media.pagesCount, existing: existing, reflowable: publication.isReflowable
        ) else { return }
        let seeded = ReadingProgress(identity: publication.identity, position: position, updatedAt: Date())
        try? await progress.save(KomgaExchange.settled(seeded))
    }
}
