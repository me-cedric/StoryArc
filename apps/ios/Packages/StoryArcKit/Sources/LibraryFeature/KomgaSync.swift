public import Foundation

public import Komga
public import Persistence
public import StoryArcCore

/// Telling a Komga server where the reader got to, and taking what other devices read.
///
/// `komga-server`: the position is sent when the reader leaves, a failed send is held and
/// retried on the next successful connection, and a refresh merges what other devices wrote by
/// the rules of `reading-progress`. Android's `KomgaSync` is the same set of operations.
public enum KomgaSync {

    /// Sends one write, keeping it for later if the server is not there.
    ///
    /// A success drops any write held earlier for the same book: this one is the truth now, and
    /// an older held page would be the next flush's to send and move the server back.
    public static func report(
        _ held: KomgaUnsent,
        to address: KomgaAddress?,
        in store: KomgaProgressStore,
        progress: ProgressStore? = nil,
        configuration: URLSessionConfiguration? = nil
    ) async {
        guard let address else { return store.hold(held) }
        do {
            try await send(KomgaClient(address: address, configuration: configuration), held)
            store.drop(held.key)
            await stampSynced(held, in: store, into: progress)
        } catch {
            store.hold(held)
        }
    }

    /// Sends everything held for one server. What still fails stays held: a server that is
    /// down now was down when the book was read, and dropping the write would lose exactly
    /// the reader this feature exists for. Returns what the server took.
    @discardableResult
    public static func flush(
        _ sourceId: String,
        to address: KomgaAddress,
        in store: KomgaProgressStore,
        progress: ProgressStore? = nil,
        configuration: URLSessionConfiguration? = nil
    ) async -> [KomgaUnsent] {
        let held = store.unsent().filter { $0.origin.sourceId == sourceId }
        guard !held.isEmpty else { return [] }
        let client = KomgaClient(address: address, configuration: configuration)
        var delivered: [KomgaUnsent] = []
        for each in held {
            do {
                try await send(client, each)
                delivered.append(each)
            } catch KomgaError.routeMissing {
                // A server that lacks the route can never take it: holding it would resend forever.
                delivered.append(each)
            } catch {
                continue
            }
        }
        store.sent(delivered)
        for each in delivered { await stampSynced(each, in: store, into: progress) }
        return delivered
    }

    /// The write a held entry stands for.
    static func send(_ client: KomgaClient, _ held: KomgaUnsent) async throws {
        if held.unread { return try await client.markUnread(bookId: held.origin.bookId) }
        if let page = held.page {
            return try await client.setProgress(
                bookId: held.origin.bookId, page: page, completed: held.completed ?? false
            )
        }
        if held.completed == true { try await client.markRead(bookId: held.origin.bookId) }
    }

    /// Stamps the local record of a position the server has taken as synchronised, so the next
    /// merge reads it as untouched. Silent when there is no record or the write was a mark.
    private static func stampSynced(
        _ held: KomgaUnsent, in store: KomgaProgressStore, into progress: ProgressStore?
    ) async {
        guard held.page != nil, let progress,
              let existing = try? await progress.progress(for: PublicationIdentity(
                  serverIdentifier: held.origin.serverIdentifier))
        else { return }
        try? await progress.save(KomgaExchange.settled(existing))
    }

    /// Writes the merged records. A record still owed is written as it stands and stamped once
    /// the server took it. For one the server won, the held write is stale: sending it would
    /// move the server back, and the stamp would hide that.
    private static func save(
        _ pull: ProgressPull, origins: [String: KomgaOrigin], in store: KomgaProgressStore, into progress: ProgressStore
    ) async {
        let owing = Set(pull.toPush.map(\.identity.stableID))
        for record in pull.toSave {
            let stillOwed = owing.contains(record.identity.stableID)
            try? await progress.save(stillOwed ? record : KomgaExchange.settled(record))
            if !stillOwed, let origin = origins[record.identity.stableID] {
                store.drop(KomgaUnsent(origin: origin).key)
            }
        }
    }

    /// Takes what the server says other devices have read, for the books of one listing that
    /// this device has opened, and merges it in by ``ProgressPull``.
    ///
    /// A book this device never opened is skipped: the position is real and the publication is
    /// not, and inventing an identity for it would be inventing a reading. A pull that finds
    /// the server behind sends the local position back through the held queue.
    @discardableResult
    public static func pull(
        _ books: [KomgaBook],
        of sourceId: String,
        to address: KomgaAddress?,
        in store: KomgaProgressStore,
        into progress: ProgressStore,
        configuration: URLSessionConfiguration? = nil
    ) async -> [KavitaConflict] {
        var remote: [ReadingProgress] = []
        var local: [String: ReadingProgress] = [:]
        var titles: [String: String] = [:]
        var origins: [String: KomgaOrigin] = [:]
        for book in books {
            guard let server = book.readProgress,
                  let id = store.publication(forBook: book.id, on: sourceId),
                  let origin = store.origin(of: id),
                  let held = try? await progress.progress(for: PublicationIdentity(
                      serverIdentifier: origin.serverIdentifier))
            else { continue }
            let key = held.identity.stableID
            local[key] = held
            titles[key] = book.title
            origins[key] = origin
            var said = held
            said.position = KomgaExchange.position(
                readingTo: server.page, of: max(book.media.pagesCount, origin.pages), like: held.position
            )
            // The server's own finished state, not the local one copied forward: the merge's
            // "either side finished wins" rule must see a server that finished a book this
            // device had not.
            let wasFinished = said.isFinished
            said.isFinished = server.completed
            if server.completed, !wasFinished { said.finishedAt = Date() }
            said.updatedAt = Date()
            remote.append(said)
        }

        let pull = ProgressPull.merging(remote: remote) { local[$0.stableID] }
        await save(pull, origins: origins, in: store, into: progress)
        for record in pull.toPush {
            guard let origin = origins[record.identity.stableID],
                  let body = KomgaExchange.write(
                      position: record.position, isFinished: record.isFinished, pages: origin.pages
                  )
            else { continue }
            await report(
                KomgaUnsent(origin: origin, page: body.page, completed: body.completed),
                to: address, in: store, progress: progress, configuration: configuration
            )
        }
        if let address {
            await flush(sourceId, to: address, in: store, progress: progress, configuration: configuration)
        }
        return pull.conflicts.map {
            KavitaConflict(
                title: titles[$0.resolved.identity.stableID] ?? "", resolved: $0.resolved, discarded: $0.discarded
            )
        }
    }
}
