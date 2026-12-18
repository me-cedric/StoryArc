public import Foundation
public import StoryArcCore

/// Which Komga book a publication came from. The reader knows nothing about Komga: it opens a
/// file. This is the note the browser leaves, so that when the reader closes the app can tell
/// the server where they got to. Android's `KomgaOrigin` is the same record.
public struct KomgaOrigin: Sendable, Equatable, Codable {
    public let sourceId: String
    public let bookId: String
    /// How many pages Komga counts, or 0 when it did not say. A reflowable book has no page on
    /// Komga that matches a position, so for it only `completed` is exchanged.
    public let pages: Int

    public init(sourceId: String, bookId: String, pages: Int = 0) {
        self.sourceId = sourceId
        self.bookId = bookId
        self.pages = pages
    }

    /// ADR-0006's first identity rule. Nil when ``sourceId`` is not an identifier: a server
    /// identity scoped to no source could file two servers' books as one.
    public var serverIdentifier: PublicationIdentity.ServerIdentifier? {
        UUID(uuidString: sourceId).map {
            PublicationIdentity.ServerIdentifier(sourceID: $0, remoteID: "book:\(bookId)")
        }
    }
}

/// A write Komga has not taken yet. One per book: the latest wins.
public struct KomgaUnsent: Sendable, Equatable, Codable {
    public let origin: KomgaOrigin
    /// The page to write, counted from 1. Nil when only the read state is written.
    public let page: Int?
    /// True or false writes the read state. Nil leaves it as the server has it.
    public let completed: Bool?
    /// Drops the progress, which is how a book is marked unread.
    public let unread: Bool

    public init(origin: KomgaOrigin, page: Int? = nil, completed: Bool? = nil, unread: Bool = false) {
        self.origin = origin
        self.page = page
        self.completed = completed
        self.unread = unread
    }

    public var key: String { "\(origin.sourceId):\(origin.bookId)" }
}

/// How a local position and Komga's `page` and `completed` stand for one another. Pure, so both
/// platforms assert the same cases without a server. Android's `KomgaExchange` is the same.
public enum KomgaExchange {
    /// What to write for a position, or nil when there is nothing to say.
    public static func write(position: ReadingPosition, isFinished: Bool, pages: Int) -> KomgaUnsent.Body? {
        switch position {
        case let .page(index, total):
            let count = pages > 0 ? pages : total
            guard count > 0 else { return isFinished ? .init(page: nil, completed: true) : nil }
            let page = min(max(0, index), count - 1) + 1
            return .init(page: page, completed: isFinished || page >= count)
        case .reflowable, .listening:
            return isFinished ? .init(page: nil, completed: true) : nil
        }
    }

    /// The position Komga's page describes, in the form the local record already has.
    public static func position(readingTo page: Int, of pages: Int, like local: ReadingPosition?) -> ReadingPosition {
        let paged: ReadingPosition = pages > 0
            ? .page(index: min(max(0, page - 1), pages - 1), of: pages)
            : .page(index: 0, of: 0)
        guard case .reflowable? = local else { return paged }
        return .reflowable(progression: paged.fraction, locator: "")
    }

    /// The position to write for a book about to be opened for the first time, or nil. Only a
    /// first open is seeded, so what a reader left on this device is never replaced.
    public static func openSeed(
        page: Int, of pages: Int, existing: ReadingProgress?, reflowable: Bool = false
    ) -> ReadingPosition? {
        guard existing == nil, page > 0, pages > 0 else { return nil }
        let paged = position(readingTo: page, of: pages, like: nil)
        return reflowable ? .reflowable(progression: paged.fraction, locator: "") : paged
    }

    /// The record to file before a book is opened for the first time, or nil. A book the server
    /// calls completed is filed finished at its last page: left unfiled, closing it would write
    /// page one with `completed: false` and mark it unread on the server.
    public static func openSeedRecord(
        identity: PublicationIdentity, page: Int, of pages: Int, completed: Bool,
        existing: ReadingProgress?, reflowable: Bool = false, at now: Date = Date()
    ) -> ReadingProgress? {
        guard let position = openSeed(
            page: completed ? pages : page, of: pages, existing: existing, reflowable: reflowable
        ) else { return nil }
        return settled(ReadingProgress(
            identity: identity, position: position, isFinished: completed,
            finishedAt: completed ? now : nil, updatedAt: now
        ))
    }

    /// The record a server has just taken this position from, or agreed it with. The stamp is
    /// what lets a merge tell "changed since the last sync" from "untouched".
    public static func settled(_ record: ReadingProgress) -> ReadingProgress {
        var stamped = record
        stamped.syncedPosition = record.position
        return stamped
    }
}

public extension KomgaUnsent {
    /// What a position becomes on the wire.
    struct Body: Sendable, Equatable {
        public let page: Int?
        public let completed: Bool

        public init(page: Int?, completed: Bool) {
            self.page = page
            self.completed = completed
        }
    }
}
