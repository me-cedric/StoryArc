import Foundation
import StoryArcCore
import Testing

@testable import Audiobookshelf

/// Mirrors Android's `AudiobookshelfProgressTest`, case for case.
@Suite("Audiobookshelf progress")
struct AudiobookshelfProgressTests {
    private let parts = [100.0, 200.0]

    private func position(_ seconds: Double) -> ReadingPosition {
        AudiobookshelfProgress.position(seconds: seconds, partSeconds: parts)
    }

    private func record(_ position: ReadingPosition, finished: Bool = false) -> ReadingProgress {
        ReadingProgress(
            identity: PublicationIdentity(contentDigest: "a"), position: position, isFinished: finished,
            updatedAt: Date(timeIntervalSince1970: 1_700_000_000))
    }

    @Test func aPositionBecomesSecondsFromTheStartOfTheBook() {
        #expect(AudiobookshelfProgress.seconds(part: 1, offset: 30, partSeconds: parts) == 130)
        #expect(AudiobookshelfProgress.seconds(part: 0, offset: 5, partSeconds: parts) == 5)
    }

    @Test func secondsBecomeAPartAndAnOffset() {
        #expect(position(130) == .listening(part: 1, partCount: 2, offset: 30, of: 200))
        #expect(position(99) == .listening(part: 0, partCount: 2, offset: 99, of: 100))
        #expect(position(100) == .listening(part: 1, partCount: 2, offset: 0, of: 200))
    }

    @Test func aTimePastTheEndClampsToTheEndOfTheLastPartAndANegativeTimeToTheStart() {
        #expect(position(9999) == .listening(part: 1, partCount: 2, offset: 200, of: 200))
        #expect(position(-5) == .listening(part: 0, partCount: 2, offset: 0, of: 100))
    }

    @Test func aRemoteThatIsAheadIsAdoptedAndOneThatIsBehindKeepsLocal() {
        let local = record(.listening(part: 0, partCount: 2, offset: 50, of: 100))

        let ahead = AudiobookshelfProgress.merge(AbsProgress(currentTime: 150), into: local, partSeconds: parts)
        guard case let .adoptRemote(adopted) = ahead else { Issue.record("expected adoptRemote"); return }
        #expect(adopted.position == .listening(part: 1, partCount: 2, offset: 50, of: 200))

        let behind = AudiobookshelfProgress.merge(AbsProgress(currentTime: 10), into: local, partSeconds: parts)
        guard case .keepLocalAndPush = behind
        else { Issue.record("expected keepLocalAndPush"); return }
    }

    @Test func finishedIsStickyInBothDirections() {
        let local = record(.listening(part: 0, partCount: 2, offset: 5, of: 100))
        let finished = AudiobookshelfProgress.merge(
            AbsProgress(currentTime: 1, isFinished: true, lastUpdate: 7000), into: local, partSeconds: parts)
        guard case let .adoptRemote(adopted) = finished else { Issue.record("expected adoptRemote"); return }
        #expect(adopted.finishedAt == Date(timeIntervalSince1970: 7))

        let done = record(.listening(part: 1, partCount: 2, offset: 200, of: 200), finished: true)
        let stale = AudiobookshelfProgress.merge(AbsProgress(currentTime: 5), into: done, partSeconds: parts)
        guard case .keepLocalAndPush = stale
        else { Issue.record("expected keepLocalAndPush"); return }
    }
}
