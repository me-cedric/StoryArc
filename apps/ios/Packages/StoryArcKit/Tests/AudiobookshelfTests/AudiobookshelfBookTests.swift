import Catalogue
import Foundation
import Persistence
import StoryArcCore
import Testing

@testable import Audiobookshelf

/// Mirrors Android's `AudiobookshelfBookTest`, case for case.
@Suite("Audiobookshelf book")
struct AudiobookshelfBookTests {
    private let identity = PublicationIdentity(contentDigest: "a")

    private func item(_ json: String) throws -> AbsItem {
        try JSONDecoder().decode(AbsItem.self, from: Data(json.utf8))
    }

    @Test func severalFilesPlayAsFilesAndEachIsNamedByTheChapterThatStartsInIt() throws {
        let origin = AudiobookshelfOrigin(sourceId: "s", item: try item(AbsFixtures.item))
        #expect(origin.partSeconds == [100, 200])
        // Chapter "One" starts in file 1; "Two" starts at 150.5, inside file 2.
        #expect(origin.partTitles == ["One", "Two"])
        #expect(origin.chapters.isEmpty)
    }

    @Test func aFileWithNoChapterStartingInItIsNamedByItsFileName() throws {
        let plain = AbsFixtures.item.replacingOccurrences(
            of: #""chapters":\[.*\]"#, with: #""chapters":[]"#, options: .regularExpression)
        #expect(AudiobookshelfOrigin(sourceId: "s", item: try item(plain)).partTitles == ["01", "02"])
    }

    @Test func oneFileWithChaptersPlaysAsItsChapters() throws {
        let one = #"""
        {"id":"li_2","media":{"duration":300.0,"audioFiles":[{"index":1,"ino":"9","duration":300.0}],
        "chapters":[{"id":0,"start":0,"end":100,"title":"A"},{"id":1,"start":100,"end":300,"title":"B"}]}}
        """#
        let origin = AudiobookshelfOrigin(sourceId: "s", item: try item(one))
        #expect(origin.partSeconds == [100, 200])
        #expect(origin.chapters.map(\.title) == ["A", "B"])
    }

    @Test func oneFileWithNoChaptersIsOnePart() throws {
        let one = #"{"id":"li_3","media":{"audioFiles":[{"index":1,"ino":"9","duration":300.0}]}}"#
        #expect(AudiobookshelfOrigin(sourceId: "s", item: try item(one)).partSeconds == [300])
    }

    @Test func anOriginSurvivesTheFileInTheBookFolderAndAFolderWithoutOneReadsNil() throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        #expect(AudiobookshelfOrigin.read(from: folder) == nil)
        let origin = AudiobookshelfOrigin(sourceId: "s", item: try item(AbsFixtures.item))
        try origin.write(to: folder)
        #expect(AudiobookshelfOrigin.read(from: folder) == origin)
    }

    private func local(_ position: ReadingPosition) -> ReadingProgress {
        ReadingProgress(identity: identity, position: position, updatedAt: Date(timeIntervalSince1970: 1_700_000_000))
    }

    @Test func aServerRecordWithNoLocalOneSeedsASyncedRecord() {
        let saved = AudiobookshelfSync.settle(
            remote: AbsProgress(currentTime: 150, duration: 300), local: nil, identity: identity,
            partSeconds: [100, 200])
        #expect(saved?.position == .listening(part: 1, partCount: 2, offset: 50, of: 200))
        #expect(saved?.syncedPosition == saved?.position)
    }

    @Test func noServerRecordLeavesTheLocalOneAndABehindServerKeepsIt() {
        let here = local(.listening(part: 1, partCount: 2, offset: 50, of: 200))
        #expect(AudiobookshelfSync.settle(remote: nil, local: here, identity: identity, partSeconds: [100, 200]) == nil)
        #expect(
            AudiobookshelfSync.settle(
                remote: AbsProgress(currentTime: 10), local: here, identity: identity, partSeconds: [100, 200]) == nil)
    }

    @Test func aServerThatIsAheadIsAdoptedAndStampedAsSynced() {
        let here = local(.listening(part: 0, partCount: 2, offset: 5, of: 100))
        let saved = AudiobookshelfSync.settle(
            remote: AbsProgress(currentTime: 150), local: here, identity: identity, partSeconds: [100, 200])
        #expect(saved?.position == .listening(part: 1, partCount: 2, offset: 50, of: 200))
        #expect(saved?.syncedPosition == saved?.position)
    }

    @Test func aBookOpenedWithNoRecordAndNoAnswerMayNotPushAndAnyOtherMay() {
        var gate = AudiobookshelfPushGate()
        gate.opened("a", hadLocalRecord: false, pullAnswered: false)
        gate.opened("b", hadLocalRecord: true, pullAnswered: false)
        gate.opened("c", hadLocalRecord: false, pullAnswered: true)
        #expect(!gate.mayPush("a"))
        #expect(gate.mayPush("b"))
        #expect(gate.mayPush("c"))
        #expect(!gate.mayPush("never opened"))
        // A later open that fails the rule closes a gate an earlier one opened.
        gate.opened("c", hadLocalRecord: false, pullAnswered: false)
        #expect(!gate.mayPush("c"))
    }

    @Test func aStartPositionIsNotSentOverAFinishedBookButAFinishAndAnyOtherSaveAre() {
        let start = local(.listening(part: 0, partCount: 2, offset: 0, of: 100))
        var done = local(.listening(part: 1, partCount: 2, offset: 200, of: 200))
        done.isFinished = true
        #expect(!AudiobookshelfSync.mayPush(start, over: done))
        #expect(AudiobookshelfSync.mayPush(done, over: done))
        #expect(AudiobookshelfSync.mayPush(start, over: start))
        #expect(AudiobookshelfSync.mayPush(start, over: nil))
    }

    @Test func aGateAnEarlierOpenOpenedIsClosedWhenTheNextOpenBegins() {
        var gate = AudiobookshelfPushGate()
        gate.opened("a", hadLocalRecord: true, pullAnswered: true)
        gate.opened("b", hadLocalRecord: true, pullAnswered: true)
        gate.close("a")
        #expect(!gate.mayPush("a"))
        #expect(gate.mayPush("b"))
    }

    @Test func thePullTimeoutIsFourSeconds() {
        #expect(AudiobookshelfSync.pullTimeout == .seconds(4))
    }

    @Test func theTokenIsStoredInTheBearerFormatAndPrintedNowhere() throws {
        let address = try #require(URL(string: "https://abs.example"))
        let account = AudiobookshelfAccount(address: address, user: "root", token: "tok123")
        #expect(OpdsCredential(stored: AudiobookshelfSources.stored(account)) == .bearer(token: "tok123"))
        #expect(!"\(account)".contains("tok123"))
        #expect(!"\(AudiobookshelfOrigin(sourceId: "s", item: try item(AbsFixtures.item)))".contains("tok123"))
    }
}
