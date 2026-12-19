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

    @Test("Removing a source deletes its books and leaves those of another source")
    func removeBooksOfOneSource() throws {
        let root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let json = #"{"id":"li_1","media":{"audioFiles":[{"index":1,"ino":"9","duration":300.0}]}}"#
        let item = try JSONDecoder().decode(AbsItem.self, from: Data(json.utf8))
        let gone = UUID()
        let kept = UUID()
        var folders: [UUID: URL] = [:]
        for (index, source) in [gone, kept].enumerated() {
            let folder = root.appending(path: "audiobookshelf-li_\(index)/Book", directoryHint: .isDirectory)
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try AudiobookshelfOrigin(sourceId: source.uuidString, item: item).write(to: folder)
            folders[source] = folder
        }

        AudiobookshelfSession.removeBooks(of: gone, under: root)

        #expect(!FileManager.default.fileExists(atPath: try #require(folders[gone]).path))
        #expect(!FileManager.default.fileExists(atPath: try #require(folders[gone]).deletingLastPathComponent().path))
        #expect(FileManager.default.fileExists(atPath: try #require(folders[kept]).path))
    }
}
