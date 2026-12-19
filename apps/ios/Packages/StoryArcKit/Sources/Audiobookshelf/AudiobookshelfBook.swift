public import Foundation

internal import Catalogue
public import Persistence
public import StoryArcCore

/// The account a saved Audiobookshelf source answers for. Android's `AbsSource` is the same.
public enum AudiobookshelfSources {
    /// The token as the Keychain holds it: the catalogue's own bearer format.
    public static func stored(_ account: AudiobookshelfAccount) -> String {
        OpdsCredential.bearer(token: account.token).stored
    }

    /// Nil for another kind, a source with no address, or one whose token has gone.
    public static func account(for source: Source, credentials: CredentialStore?) -> AudiobookshelfAccount? {
        guard source.kind == .audiobookshelfServer,
              let locator = source.locator, let address = URL(string: locator),
              let reference = source.credentialReference,
              let stored = credentials?.secret(for: reference),
              case let .bearer(token)? = OpdsCredential(stored: stored)
        else { return nil }
        let user = source.displayName.components(separatedBy: " \u{b7} ").first ?? source.displayName
        return AudiobookshelfAccount(address: address, user: user, token: token)
    }
}

/// What the app keeps beside a downloaded book: which server item it is, how long each part the
/// player plays is, and the server's chapters. One file in the book's folder, so it goes when
/// the book does. Android's `AbsOrigin` is the same record.
public struct AudiobookshelfOrigin: Codable, Sendable, Equatable {
    public static let fileName = "storyarc-audiobookshelf.json"

    public let sourceId: String
    public let itemId: String
    /// Seconds of each part the player plays: the chapters of a one-file book, else the files.
    public let partSeconds: [Double]
    /// The server's chapters, which the player uses for a one-file book.
    public let chapters: [AbsChapter]
    /// One title for each file of a book of several files.
    public let partTitles: [String]

    public init(
        sourceId: String, itemId: String, partSeconds: [Double],
        chapters: [AbsChapter] = [], partTitles: [String] = []
    ) {
        self.sourceId = sourceId
        self.itemId = itemId
        self.partSeconds = partSeconds
        self.chapters = chapters
        self.partTitles = partTitles
    }

    /// The origin of an expanded `item`. One file with chapters plays as its chapters, so the
    /// parts are the chapters. Several files play as files, each named by the chapter that
    /// starts in it, else by its file name.
    public init(sourceId: String, item: AbsItem) {
        let files = item.media.audioFiles.sorted { $0.index < $1.index }
        let chapters = item.media.chapters.sorted { $0.start < $1.start }
        if files.count == 1, !chapters.isEmpty {
            self.init(
                sourceId: sourceId, itemId: item.id, partSeconds: chapters.map { $0.end - $0.start },
                chapters: chapters)
            return
        }
        var start = 0.0
        var titles: [String] = []
        for file in files {
            let begin = start
            let within = chapters.first { $0.start >= begin && $0.start < begin + file.duration }
            start += file.duration
            let named = within?.title.trimmingCharacters(in: .whitespaces)
            titles.append(
                named.flatMap { $0.isEmpty ? nil : $0 }
                    ?? (file.filename as NSString).deletingPathExtension)
        }
        self.init(
            sourceId: sourceId, itemId: item.id, partSeconds: files.map(\.duration), partTitles: titles)
    }

    public func write(to folder: URL) throws {
        try JSONEncoder().encode(self).write(to: folder.appending(path: Self.fileName))
    }

    public static func read(from folder: URL) -> AudiobookshelfOrigin? {
        (try? Data(contentsOf: folder.appending(path: fileName)))
            .flatMap { try? JSONDecoder().decode(Self.self, from: $0) }
    }
}

/// Pull on open and push on save, for a downloaded Audiobookshelf book. Android's
/// `AudiobookshelfSync` is the same set of rules.
public enum AudiobookshelfSync {
    /// The pull holds the opening of a book, so it is short.
    public static let pullTimeout: Duration = .seconds(4)

    /// What a pull settled: the record to save, if any, and whether the server answered at all.
    public struct Pulled: Sendable, Equatable {
        public let save: ReadingProgress?
        public let answered: Bool
    }

    /// The record to save after the server said `remote`, or nil to leave the local one. Pure.
    public static func settle(
        remote: AbsProgress?, local: ReadingProgress?, identity: PublicationIdentity, partSeconds: [Double]
    ) -> ReadingProgress? {
        guard let remote else { return nil }
        guard let local else {
            let updated = Date(timeIntervalSince1970: Double(remote.lastUpdate) / 1000)
            return ReadingProgress.settledForAudiobookshelf(
                ReadingProgress(
                    identity: identity,
                    position: AudiobookshelfProgress.position(seconds: remote.currentTime, partSeconds: partSeconds),
                    isFinished: remote.isFinished,
                    finishedAt: remote.isFinished ? updated : nil,
                    updatedAt: updated))
        }
        switch AudiobookshelfProgress.merge(remote, into: local, partSeconds: partSeconds) {
        case let .adoptRemote(record): return ReadingProgress.settledForAudiobookshelf(record)
        case let .conflict(resolved, _): return ReadingProgress.settledForAudiobookshelf(resolved)
        case .keepLocalAndPush: return nil
        }
    }

    /// Asks the server for its position, for at most ``pullTimeout``. A failed or late answer is
    /// `answered == false`, and playback goes on from the local position.
    public static func pull(
        client: AudiobookshelfClient, account: AudiobookshelfAccount, origin: AudiobookshelfOrigin,
        identity: PublicationIdentity, local: ReadingProgress?
    ) async -> Pulled {
        let answer: AbsProgress?? = await withTaskGroup(of: AbsProgress??.self) { group in
            // A throw is no answer: only a reply, with a record or without one, opens the push gate.
            group.addTask {
                do { return .some(try await client.progress(account, id: origin.itemId)) } catch { return .none }
            }
            group.addTask {
                try? await Task.sleep(for: pullTimeout)
                return .none
            }
            let first = await group.next() ?? .none
            group.cancelAll()
            return first
        }
        guard let answer else { return Pulled(save: nil, answered: false) }
        return Pulled(
            save: settle(remote: answer, local: local, identity: identity, partSeconds: origin.partSeconds),
            answered: true)
    }

    /// Whether a saved position may go. The store keeps finished sticky, so a listener who plays a
    /// finished book again saves start positions that say unfinished, and sending one would erase the
    /// finished flag on the server.
    public static func mayPush(_ record: ReadingProgress, over stored: ReadingProgress?) -> Bool {
        record.isFinished || stored?.isFinished != true
    }

    /// Sends a saved position. False when it did not go; the next save sends again. Only a
    /// listening position is sent, since the server's one number is seconds into the book.
    public static func push(
        client: AudiobookshelfClient, account: AudiobookshelfAccount, origin: AudiobookshelfOrigin,
        record: ReadingProgress
    ) async -> Bool {
        guard case let .listening(part, _, offset, _) = record.position else { return false }
        let seconds = AudiobookshelfProgress.seconds(part: part, offset: offset, partSeconds: origin.partSeconds)
        do {
            try await client.push(
                account, id: origin.itemId, currentTime: seconds, duration: origin.partSeconds.reduce(0, +),
                finished: record.isFinished)
            return true
        } catch { return false }
    }
}

extension ReadingProgress {
    fileprivate static func settledForAudiobookshelf(_ record: ReadingProgress) -> ReadingProgress {
        var stamped = record
        stamped.syncedPosition = record.position
        return stamped
    }
}

/// Which books may push in this session. A book opened with no local record and no server answer
/// has only a start position, and sending that would replace the server's real one.
public struct AudiobookshelfPushGate: Sendable {
    private var open: Set<String> = []

    public init() {}

    public mutating func opened(_ publicationId: String, hadLocalRecord: Bool, pullAnswered: Bool) {
        if hadLocalRecord || pullAnswered { open.insert(publicationId) } else { open.remove(publicationId) }
    }

    /// Closes a book's gate when an open begins: the pull that decides it again comes later.
    public mutating func close(_ publicationId: String) { open.remove(publicationId) }

    public func mayPush(_ publicationId: String) -> Bool { open.contains(publicationId) }
}
