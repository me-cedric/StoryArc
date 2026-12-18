import Foundation
import Testing

@testable import Formats
@testable import StoryArcCore

/// Reads the shared corpus. Android's `EpubMediaOverlayTest` asserts the same cases.
private struct OverlayEntry: Decodable {
    struct Passage: Decodable {
        let text: String
        let audio: String
        let begin: Double
        let end: Double
    }

    let file: String
    let expectedOverlayPassages: [Passage]?
}

@Suite("EPUB media overlay")
struct EpubMediaOverlayTests {
    private func reader(_ name: String) async throws -> EpubReader {
        try await EpubReader(source: try FileSource(url: FixtureCorpus.url("ebooks/\(name)")))
    }

    private func expected(_ name: String) throws -> [OverlayEntry.Passage] {
        struct Manifest: Decodable { let ebooks: [OverlayEntry] }
        let data = try Data(contentsOf: FixtureCorpus.url("manifest.json"))
        let all = try JSONDecoder().decode(Manifest.self, from: data).ebooks
        return try #require(all.first { $0.file == "ebooks/\(name)" }?.expectedOverlayPassages)
    }

    @Test("The narrated fixture gives the passages the manifest names",
          arguments: ["narrated.epub", "overlay-hostile.epub"])
    func matchesManifest(name: String) async throws {
        let track = try await reader(name).mediaOverlay()
        let got = track.passages.map {
            let text = $0.resource + ($0.fragment.map { "#" + $0 } ?? "")
            return OverlayEntry.Passage(text: text, audio: $0.audio, begin: $0.begin, end: $0.end ?? -1)
        }
        let want = try expected(name)
        #expect(got.map(\.text) == want.map(\.text))
        #expect(got.map(\.audio) == want.map(\.audio))
        #expect(got.map(\.begin) == want.map(\.begin))
        #expect(got.map(\.end) == want.map(\.end))
    }

    @Test("A book with no SMIL entry has no narration")
    func plainBook() async throws {
        let plain = try await reader("fixture.epub")
        #expect(!plain.hasMediaOverlay)
        #expect(await plain.mediaOverlay().isEmpty)
        #expect(try await reader("narrated.epub").hasMediaOverlay)
    }

    @Test("Audio is copied out of the container, once")
    func copiesAudio() async throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: "overlay-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: directory) }
        let book = try await reader("narrated.epub")
        let first = try await book.overlayAudio("OEBPS/audio/a1.wav", in: directory)
        #expect(try Data(contentsOf: first).count == 8044)
        #expect(try await book.overlayAudio("OEBPS/audio/a1.wav", in: directory) == first)
    }

    @Test("Audio whose bytes pass the cap is refused whatever its entry declares")
    func refusesAudioOverTheCap() async throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: "overlay-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let forged = directory.appending(path: "forged.epub")
        var bytes = try Data(contentsOf: FixtureCorpus.url("ebooks/narrated.epub"))
        let name = Data("OEBPS/audio/a1.wav".utf8)
        let header = try #require(Self.centralHeader(named: name, in: bytes))
        for offset in 24...27 { bytes[header + offset] = 0 }
        try bytes.write(to: forged)

        let book = try await EpubReader(source: try FileSource(url: forged))
        await #expect(throws: EpubError.self) {
            _ = try await book.overlayAudio("OEBPS/audio/a1.wav", in: directory, maxBytes: 1000)
        }
        let copy = try await book.overlayAudio("OEBPS/audio/a1.wav", in: directory, maxBytes: 9000)
        #expect(try Data(contentsOf: copy).count == 8044)
    }

    @Test("Two paths that differ only by a slash and an underscore do not share a file")
    func namesDoNotCollide() async throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: "overlay-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        // The name that the old scheme gave this path, holding the audio of another entry.
        try Data("not this one".utf8).write(to: directory.appending(path: "OEBPS_audio_a1.wav"))
        let copy = try await reader("narrated.epub").overlayAudio("OEBPS/audio/a1.wav", in: directory)
        #expect(try Data(contentsOf: copy).count == 8044)
    }

    /// Where the central directory header of the entry called `name` starts.
    private static func centralHeader(named name: Data, in bytes: Data) -> Int? {
        let signature = Data([0x50, 0x4B, 0x01, 0x02])
        var at = bytes.startIndex
        while let found = bytes.range(of: signature, in: at..<bytes.endIndex)?.lowerBound {
            let length = Int(bytes[found + 28]) | Int(bytes[found + 29]) << 8
            if bytes[(found + 46)..<(found + 46 + length)] == name { return found }
            at = found + 1
        }
        return nil
    }

    @Test("An entry that is not in the container is refused")
    func refusesMissingAudio() async throws {
        let book = try await reader("narrated.epub")
        await #expect(throws: EpubError.self) {
            _ = try await book.overlayAudio("OEBPS/audio/none.wav", in: FileManager.default.temporaryDirectory)
        }
    }
}
