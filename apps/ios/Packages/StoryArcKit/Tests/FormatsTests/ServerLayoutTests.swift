import Foundation
import Testing

@testable import Formats

/// A book downloaded from a server carries a note beside its audio with the server's chapters and
/// part names. Android's `AudiobookFolder` reads the same note, so a one-file book plays as the
/// server's chapters, not as the one the file's own markers might give.
@Suite("Server layout in an audiobook folder")
struct ServerLayoutTests {
    private func folder(_ note: String?, files: [String]) throws -> URL {
        let url = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        for name in files { try Data([0, 1, 2]).write(to: url.appending(path: name)) }
        if let note { try Data(note.utf8).write(to: url.appending(path: "storyarc-audiobookshelf.json")) }
        return url
    }

    @Test("One file with the server's chapters plays as those chapters")
    func oneFileWithChapters() async throws {
        let note = #"{"chapters":[{"id":0,"start":0,"end":100,"title":"A"},"#
            + #"{"id":1,"start":100,"end":300,"title":"B"}]}"#
        let url = try folder(note, files: ["000-book.m4b"])
        defer { try? FileManager.default.removeItem(at: url) }
        let book = await AudiobookReader.read(folderAt: url)
        #expect(book.parts.map(\.title) == ["A", "B"])
        #expect(book.parts.map(\.start) == [0, 100])
        #expect(book.parts.map(\.duration) == [100, 200])
        #expect(book.parts.allSatisfy { $0.url.lastPathComponent == "000-book.m4b" })
    }

    @Test("A note with no chapters, or no note at all, changes nothing")
    func noChaptersLeavesTheFileAlone() async throws {
        for note in [#"{"partTitles":["x"]}"#, "not json", nil] {
            let url = try folder(note, files: ["000-book.m4b"])
            defer { try? FileManager.default.removeItem(at: url) }
            // The bytes are not audio, so the part is counted as unreadable: the note added no part.
            let book = await AudiobookReader.read(folderAt: url)
            #expect(book.parts.isEmpty)
            #expect(book.unreadablePartCount == 1)
        }
    }
}
