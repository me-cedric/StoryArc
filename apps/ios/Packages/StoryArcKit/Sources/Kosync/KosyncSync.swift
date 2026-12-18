public import Foundation

public import Catalogue
public import Persistence
public import StoryArcCore
internal import Synchronization

/// How the configured server last answered. Never an error the reader has to dismiss.
public enum KosyncStatus: Sendable, Equatable {
    case idle, reachable, unreachable, refused
}

/// What a pull decided: a record to keep, and a record to send. Either may be absent.
struct KosyncSettled: Equatable {
    var save: ReadingProgress?
    var push: ReadingProgress?
}

/// Pull when a book opens and push when a position is saved, against the one server the reader
/// configured. Android's `KosyncSync` is the same behaviour.
///
/// The local store stays the authority and reading never waits on the server: a pull is capped
/// at four seconds, a push runs in its own task, and every failure only changes ``status``.
public enum KosyncSync {
    /// Where the account lives. No account means no request.
    nonisolated(unsafe) public static var accounts = KosyncAccountStore()

    private static let latest = Mutex<KosyncStatus>(.idle)
    private static let documents = Mutex<[String: String]>([:])
    /// Paths whose server answered this session, or that had a local record when the book opened.
    private static let pushable = Mutex<Set<String>>([])
    private static let generation = Mutex(0)

    public static var status: KosyncStatus { latest.withLock { $0 } }

    /// Whether the server accepts this account: nil when it does, else the reason. Also moves
    /// ``status``, so the Settings row and the readers agree.
    public static func check(_ account: KosyncAccount) async -> KosyncError? {
        do {
            try await KosyncClient(account: account).authorize()
            note(.reachable)
            return nil
        } catch let error as KosyncError {
            noteFailure(error)
            return error
        } catch {
            note(.unreachable)
            return .unreachable
        }
    }

    /// Asks the server where the book is, and merges the answer into the local record by the
    /// conflict rules. Call it just before the reader reads its recorded position.
    ///
    /// `fallback` stands in for a book with no local record yet, so the answer has a kind and a
    /// length to be read against; nothing is saved unless the server is ahead.
    public static func pull(
        _ identity: PublicationIdentity,
        file: URL,
        into progress: ProgressStore?,
        fallback: ReadingPosition,
        fragment: Int = 1
    ) async {
        guard let progress, let account = accounts.load(), let document = documentID(of: file) else { return }
        let local = try? await progress.progress(for: identity)
        // Nothing to merge when the server has no record, does not answer, or is too slow.
        guard let remote = await ask(
            KosyncClient(account: account), file: file, document: document, hadLocal: local != nil
        ) else { return }
        let settled = settle(remote, local: local, fallback: fallback, identity: identity, now: Date())
        if let record = settled.save { try? await progress.save(record) }
        if let record = settled.push { push(record, file: file, fragment: fragment) }
    }

    /// The server's record, or nil when it has none, does not answer or is too slow. An answer of
    /// any kind, "no record" included, lets this session push the book. Without one the reader
    /// would save position 0 and the push would send it over the real position.
    static func ask(_ client: KosyncClient, file: URL, document: String, hadLocal: Bool) async -> KosyncRemote? {
        if hadLocal { pushable.withLock { _ = $0.insert(file.path) } }
        let answer = await within(seconds: 4, { () -> Answer? in
            do {
                let found = try await client.progress(of: document)
                note(.reachable)
                return Answer(remote: found)
            } catch {
                noteFailure(error)
                return nil
            }
        })
        guard let answer else { return nil }
        pushable.withLock { _ = $0.insert(file.path) }
        return answer.remote
    }

    static func mayPush(_ file: URL) -> Bool { pushable.withLock { $0.contains(file.path) } }

    private struct Answer: Sendable { let remote: KosyncRemote? }

    /// Sends a saved position, without waiting. A burst of saves sends the last one.
    public static func push(_ record: ReadingProgress, file: URL, fragment: Int = 1) {
        guard let account = accounts.load(), mayPush(file),
              let progress = KosyncProgress.progress(for: record.position, fragment: fragment)
        else { return }
        let mine = generation.withLock { value -> Int in
            value += 1
            return value
        }
        Task.detached {
            try? await Task.sleep(for: .milliseconds(500))
            guard generation.withLock({ $0 }) == mine, let document = documentID(of: file) else { return }
            do {
                try await KosyncClient(account: account)
                    .push(document: document, progress: progress, percentage: record.position.fraction)
                note(.reachable)
            } catch {
                noteFailure(error)
            }
        }
    }

    static func settle(
        _ remote: KosyncRemote,
        local: ReadingProgress?,
        fallback: ReadingPosition,
        identity: PublicationIdentity,
        now: Date
    ) -> KosyncSettled {
        let base = local ?? ReadingProgress(identity: identity, position: fallback, updatedAt: .distantPast)
        if remote.percentage == base.position.fraction { return KosyncSettled() }
        switch KosyncProgress.merge(remote, into: base) {
        case let .adoptRemote(record): return KosyncSettled(save: settled(record, remote, now))
        case let .keepLocalAndPush(record): return KosyncSettled(push: local == nil ? nil : record)
        case let .conflict(resolved, _):
            let record = settled(resolved, remote, now)
            return KosyncSettled(save: record, push: record)
        }
    }

    /// The position came from the server or goes to it, so the next merge must not read it as a
    /// change. A reflowable position the server moved has no locator of its own, only a
    /// fraction: a kept locator would win on reopen and the adoption would not show.
    private static func settled(_ record: ReadingProgress, _ remote: KosyncRemote, _ now: Date) -> ReadingProgress {
        var kept = record
        if case let .reflowable(progression, _, _) = record.position, progression == min(1, max(0, remote.percentage)) {
            kept.position = .reflowable(progression: progression, locator: "")
        }
        kept.syncedPosition = kept.position
        kept.updatedAt = now
        return kept
    }

    private static func noteFailure(_ error: any Error) {
        note(error as? KosyncError == .refused ? .refused : .unreachable)
    }

    private static func note(_ status: KosyncStatus) {
        latest.withLock { $0 = status }
    }

    /// The book's name on the server, or nil for an address this app cannot sample (a stream).
    static func documentID(of url: URL) -> String? {
        guard url.isFileURL else { return nil }
        if let known = documents.withLock({ $0[url.path] }) { return known }
        guard let handle = try? FileHandle(forReadingFrom: url) else { return nil }
        defer { try? handle.close() }
        guard let named = try? KosyncDocumentID.make(read: { offset, length in
            try handle.seek(toOffset: UInt64(offset))
            return try handle.read(upToCount: length)
        }) else { return nil }
        documents.withLock { $0[url.path] = named }
        return named
    }

    /// Runs `work`, giving up with nil when it takes longer than `seconds`.
    private static func within<T: Sendable>(seconds: Double, _ work: @escaping @Sendable () async -> T?) async -> T? {
        await withTaskGroup(of: T?.self) { group in
            group.addTask { await work() }
            group.addTask {
                try? await Task.sleep(for: .seconds(seconds))
                return nil
            }
            let first = await group.next()
            group.cancelAll()
            return first.flatMap { $0 }
        }
    }
}
