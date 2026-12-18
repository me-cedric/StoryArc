import Foundation
import StoryArcCore
import Testing

@testable import Kosync

/// `reading-progress`, "Pull on open" and "Push on save": what a pull keeps and what it sends.
/// Android's `KosyncSyncTest` makes the same claims.
struct KosyncSyncTests {
    private let identity = PublicationIdentity(serverIdentifier: nil, contentDigest: "d", normalizedPath: nil)
    private let now = Date(timeIntervalSince1970: 1_000)

    private func remote(_ percentage: Double, _ progress: String = "") -> KosyncRemote {
        KosyncRemote(document: "doc", progress: progress, percentage: percentage, device: "KOReader", deviceID: "x")
    }

    private func local(_ position: ReadingPosition) -> ReadingProgress {
        ReadingProgress(identity: identity, position: position, updatedAt: Date(timeIntervalSince1970: 5))
    }

    @Test func aServerAheadMovesAPagePositionAndMarksItSynced() {
        let settled = KosyncSync.settle(
            remote(0.5, "6"), local: local(.page(index: 1, of: 11)),
            fallback: .page(index: 0, of: 11), identity: identity, now: now)

        #expect(settled.save?.position == .page(index: 5, of: 11))
        #expect(settled.save?.syncedPosition == settled.save?.position)
        #expect(settled.save?.updatedAt == now)
        #expect(settled.push == nil)
    }

    @Test func aServerBehindKeepsTheLocalRecordAndSendsIt() {
        let record = local(.page(index: 8, of: 11))

        let settled = KosyncSync.settle(
            remote(0.2), local: record, fallback: .page(index: 0, of: 11), identity: identity, now: now)

        #expect(settled.save == nil)
        #expect(settled.push == record)
    }

    @Test func aReflowableAdoptionDropsTheLocalLocatorSoTheFractionReopens() {
        let record = local(.reflowable(progression: 0.1, locator: "{\"href\":\"a\"}"))

        let settled = KosyncSync.settle(
            remote(0.6), local: record, fallback: .reflowable(progression: 0, locator: ""),
            identity: identity, now: now)

        #expect(settled.save?.position == .reflowable(progression: 0.6, locator: ""))
    }

    @Test func aBookWithNoLocalRecordAdoptsAServerAheadAndNeverSendsTheStandIn() {
        let fallback = ReadingPosition.page(index: 0, of: 11)

        let ahead = KosyncSync.settle(remote(1.0, "11"), local: nil, fallback: fallback, identity: identity, now: now)
        let behind = KosyncSync.settle(remote(0.0), local: nil, fallback: fallback, identity: identity, now: now)

        #expect(ahead.save?.position == .page(index: 10, of: 11))
        #expect(behind == KosyncSettled())
    }

    @Test func theSamePlaceOnBothSidesChangesNothing() {
        let settled = KosyncSync.settle(
            remote(0.5), local: local(.page(index: 5, of: 11)),
            fallback: .page(index: 0, of: 11), identity: identity, now: now)

        #expect(settled == KosyncSettled())
    }
}
