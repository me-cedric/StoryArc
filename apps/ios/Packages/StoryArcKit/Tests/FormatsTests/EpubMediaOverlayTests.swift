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

    @Test("An entry that is not in the container is refused")
    func refusesMissingAudio() async throws {
        let book = try await reader("narrated.epub")
        await #expect(throws: EpubError.self) {
            _ = try await book.overlayAudio("OEBPS/audio/none.wav", in: FileManager.default.temporaryDirectory)
        }
    }
}
