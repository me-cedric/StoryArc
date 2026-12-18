import Foundation
import StoryArcCore
import Testing

@testable import Komga

/// The same cases as Android's `KomgaExchangeTest`.
struct KomgaExchangeTests {
    @Test("A paged position is written as a page counted from 1, and the last page completes the book")
    func pagedWrite() {
        #expect(KomgaExchange.write(position: .page(index: 6, of: 20), isFinished: false, pages: 20)
            == .init(page: 7, completed: false))
        #expect(KomgaExchange.write(position: .page(index: 19, of: 20), isFinished: false, pages: 20)
            == .init(page: 20, completed: true))
        // A finished record completes whatever the page says.
        #expect(KomgaExchange.write(position: .page(index: 3, of: 20), isFinished: true, pages: 20)?.completed == true)
        // A page past the end is clamped, not sent.
        #expect(KomgaExchange.write(position: .page(index: 99, of: 20), isFinished: false, pages: 20)?.page == 20)
    }

    @Test("A reflowable position sends only completed, and nothing while the book is open")
    func reflowableWrite() {
        let reading = ReadingPosition.reflowable(progression: 0.4, locator: "x")
        #expect(KomgaExchange.write(position: reading, isFinished: false, pages: 300) == nil)
        #expect(KomgaExchange.write(position: reading, isFinished: true, pages: 300)
            == .init(page: nil, completed: true))
    }

    @Test("Komga's page becomes a position, clamped, and a reflowable local record keeps its form")
    func position() {
        #expect(KomgaExchange.position(readingTo: 7, of: 20, like: nil) == .page(index: 6, of: 20))
        #expect(KomgaExchange.position(readingTo: 99, of: 20, like: nil) == .page(index: 19, of: 20))
        let reflowable = KomgaExchange.position(
            readingTo: 11, of: 21, like: .reflowable(progression: 0, locator: "")
        )
        guard case let .reflowable(progression, locator, _) = reflowable else {
            Issue.record("not reflowable")
            return
        }
        #expect(progression == 0.5 && locator.isEmpty)
    }

    @Test("Only a first open is seeded")
    func seed() {
        let identity = PublicationIdentity(normalizedPath: "a")
        let held = ReadingProgress(identity: identity, position: .page(index: 1, of: 20), updatedAt: Date())
        #expect(KomgaExchange.openSeed(page: 7, of: 20, existing: nil) == .page(index: 6, of: 20))
        #expect(KomgaExchange.openSeed(page: 7, of: 20, existing: held) == nil)
        #expect(KomgaExchange.openSeed(page: 0, of: 20, existing: nil) == nil)
    }

    @Test("A completed book is seeded finished at its last page, so closing it does not mark it unread")
    func seedCompleted() throws {
        let identity = PublicationIdentity(normalizedPath: "a")
        let now = Date(timeIntervalSince1970: 5)
        let seeded = try #require(KomgaExchange.openSeedRecord(
            identity: identity, page: 20, of: 20, completed: true, existing: nil, at: now
        ))
        #expect(seeded.position == .page(index: 19, of: 20))
        #expect(seeded.isFinished && seeded.finishedAt == now)
        #expect(seeded.syncedPosition == seeded.position)
        #expect(KomgaExchange.write(position: seeded.position, isFinished: seeded.isFinished, pages: 20)
            == .init(page: 20, completed: true))
        let reading = try #require(KomgaExchange.openSeedRecord(
            identity: identity, page: 7, of: 20, completed: false, existing: nil
        ))
        #expect(reading.position == .page(index: 6, of: 20) && !reading.isFinished)
        let held = ReadingProgress(identity: identity, position: .page(index: 1, of: 20), updatedAt: now)
        #expect(KomgaExchange.openSeedRecord(
            identity: identity, page: 20, of: 20, completed: true, existing: held
        ) == nil)
    }

    @Test("A settled record carries the stamp")
    func settled() {
        let record = ReadingProgress(
            identity: PublicationIdentity(normalizedPath: "a"), position: .page(index: 2, of: 9), updatedAt: Date()
        )
        #expect(KomgaExchange.settled(record).syncedPosition == record.position)
    }

    @Test("The origin names the book as a server identity, and only for a real source")
    func origin() {
        let source = UUID()
        #expect(KomgaOrigin(sourceId: source.uuidString, bookId: "b1").serverIdentifier
            == .init(sourceID: source, remoteID: "book:b1"))
        #expect(KomgaOrigin(sourceId: "not-a-uuid", bookId: "b1").serverIdentifier == nil)
    }
}
