import Foundation
import Testing

@testable import Audiobookshelf
@testable import LibraryFeature

/// The names an Audiobookshelf book is kept under. Android's `AudiobookshelfOpeningTest` asserts the same.
@Suite("Audiobookshelf opening names")
struct AudiobookshelfOpeningTests {
    @Test("A name from a server is made safe and is never empty")
    func safeNames() {
        #expect(AudiobookshelfOpening.safe("../passwd") == "_passwd")
        #expect(AudiobookshelfOpening.safe("a/b") == "a_b")
        #expect(AudiobookshelfOpening.safe("...") == "book")
        #expect(AudiobookshelfOpening.safe("") == "book")
        #expect(AudiobookshelfOpening.safe(String(repeating: "x", count: 300)).count == 80)
    }

    @Test("A part is named by its place first, so the player's order is the server's")
    func partNames() {
        #expect(AudiobookshelfOpening.partName(index: 2, filename: "Chapter 2.mp3", ext: "mp3") == "002-Chapter 2.mp3")
        #expect(AudiobookshelfOpening.partName(index: 10, filename: "b.mp3", ext: "") == "010-b.m4b")
        let names = [10, 2, 1].map { AudiobookshelfOpening.partName(index: $0, filename: "f", ext: "mp3") }
        #expect(names.sorted() == ["001-f.mp3", "002-f.mp3", "010-f.mp3"])
    }

    @Test("The download id names the source, the item and the file")
    func downloadIds() {
        let id = UUID()
        #expect(AudiobookshelfOpening.downloadID("li_1", ino: "9", on: id) == "audiobookshelf:\(id.uuidString):li_1:9")
    }
}
