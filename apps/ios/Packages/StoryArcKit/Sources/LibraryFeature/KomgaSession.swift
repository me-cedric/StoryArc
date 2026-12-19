public import Foundation

public import Komga
public import Persistence
public import StoryArcCore

/// Pull on open and push on close for a Komga book that the library opens, as the browser's
/// opening does for one it opens itself. Android's `KomgaSession` is the same rule set.
///
/// A book opened here is closed to pushes until the server has answered for it: a write sent
/// before that could move the server back. Until then a close is held, and the next answered
/// pull sends it, or drops it when the server is further ([KomgaSync.pull]). A book that this
/// session never opened, the browser's, is not gated.
@MainActor
public final class KomgaSession {
    private var waiting: Set<String> = []
    private let configuration: URLSessionConfiguration

    /// The pull holds the opening of a book, so a request is short.
    public init(configuration: URLSessionConfiguration? = nil) {
        self.configuration = configuration ?? {
            let quick = URLSessionConfiguration.ephemeral
            quick.urlCache = nil
            quick.timeoutIntervalForRequest = 4
            return quick
        }()
    }

    /// Asks the server where the reader got to and merges it in. The gate opens on an answer.
    public func opened(
        _ identity: PublicationIdentity, to address: KomgaAddress?, in store: KomgaProgressStore,
        into progress: ProgressStore
    ) async {
        guard let origin = store.origin(of: identity) else { return }
        waiting.insert(origin.bookId)
        guard let address,
              let book = try? await KomgaClient(address: address, configuration: configuration)
                  .book(id: origin.bookId)
        else { return }
        await KomgaSync.pull(
            [book], of: origin.sourceId, to: address, in: store, into: progress, configuration: configuration
        )
        waiting.remove(origin.bookId)
    }

    /// Sends where the reader stopped, or holds it while the book's pull is unanswered.
    public func closed(
        _ identity: PublicationIdentity, to address: KomgaAddress?, in store: KomgaProgressStore,
        progress: ProgressStore?
    ) async {
        guard let origin = store.origin(of: identity),
              let recorded = try? await progress?.progress(for: identity),
              let body = KomgaExchange.write(
                  position: recorded.position, isFinished: recorded.isFinished, pages: origin.pages
              )
        else { return }
        await KomgaSync.report(
            KomgaUnsent(origin: origin, page: body.page, completed: body.completed),
            to: waiting.contains(origin.bookId) ? nil : address, in: store, progress: progress,
            configuration: configuration
        )
    }
}
