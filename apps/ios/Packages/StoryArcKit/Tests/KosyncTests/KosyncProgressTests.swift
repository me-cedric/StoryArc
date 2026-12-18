import Foundation
import StoryArcCore
import Testing

@testable import Kosync

/// What the app and a KOReader device say to each other about a place in a book.
///
/// Mirrors Android's `KosyncProgressTest`, case for case.
@Suite("KOReader progress")
struct KosyncProgressTests {

    private func remote(_ progress: String, _ percentage: Double) -> KosyncRemote {
        KosyncRemote(document: "d", progress: progress, percentage: percentage, device: "KOReader", deviceID: "x")
    }

    private func record(
        _ position: ReadingPosition, finished: Bool = false, synced: ReadingPosition? = nil
    ) -> ReadingProgress {
        ReadingProgress(
            identity: PublicationIdentity(contentDigest: "a"), position: position,
            isFinished: finished, updatedAt: Date(timeIntervalSince1970: 1_700_000_000),
            syncedPosition: synced
        )
    }

    @Test("A page position goes out as a page number counted from one")
    func pageOut() {
        #expect(KosyncProgress.progress(for: .page(index: 4, of: 10)) == "5")
    }

    @Test("A reflowable position goes out as the document fragment of its chapter")
    func reflowableOut() {
        let position = ReadingPosition.reflowable(progression: 0.3, locator: "x")
        #expect(KosyncProgress.progress(for: position, fragment: 3) == "/body/DocFragment[3]/body")
    }

    @Test("A listening position is not sent")
    func listeningOut() {
        #expect(KosyncProgress.progress(for: .listening(part: 0, partCount: 2, offset: 5, of: 60)) == nil)
    }

    @Test("A page number from the server is a page")
    func pageIn() {
        let result = KosyncProgress.position(from: remote("7", 0.6), like: .page(index: 0, of: 10))
        #expect(result == .page(index: 6, of: 10))
    }

    @Test("A page number past the end falls back to the percentage")
    func pagePastEnd() {
        let result = KosyncProgress.position(from: remote("99", 0.5), like: .page(index: 0, of: 11))
        #expect(result == .page(index: 5, of: 11))
    }

    @Test("A progress that is not a number falls back to the percentage")
    func pageFromXpointer() {
        let result = KosyncProgress.position(from: remote("/body/DocFragment[2]/body", 1), like: .page(index: 0, of: 5))
        #expect(result == .page(index: 4, of: 5))
    }

    @Test("A reflowable position takes the percentage and keeps the local locator")
    func reflowableIn() {
        let result = KosyncProgress.position(from: remote("/body/DocFragment[2]/body", 0.25),
                                             like: .reflowable(progression: 0.9, locator: "keep"))
        #expect(result == .reflowable(progression: 0.25, locator: "keep"))
    }

    @Test("A percentage outside 0 to 1 is clamped")
    func clamp() {
        let result = KosyncProgress.position(from: remote("x", 7), like: .reflowable(progression: 0, locator: ""))
        #expect(result.fraction == 1)
    }

    @Test("A server ahead of an untouched device is adopted")
    func adopt() {
        let local = record(.page(index: 1, of: 10), synced: .page(index: 1, of: 10))
        let outcome = KosyncProgress.merge(remote("6", 0.5), into: local)
        guard case let .adoptRemote(adopted) = outcome else { Issue.record("not adopted"); return }
        #expect(adopted.position == .page(index: 5, of: 10))
    }

    @Test("A server behind is pushed to")
    func behind() {
        let local = record(.page(index: 8, of: 10))
        guard case .keepLocalAndPush = KosyncProgress.merge(remote("2", 0.1), into: local) else {
            Issue.record("not kept"); return
        }
    }

    @Test("A finished local record is never undone by a partial server")
    func finishedSticks() {
        let local = record(.page(index: 9, of: 10), finished: true)
        guard case let .keepLocalAndPush(kept) = KosyncProgress.merge(remote("1", 0.1), into: local) else {
            Issue.record("not kept"); return
        }
        #expect(kept.isFinished)
    }
}
