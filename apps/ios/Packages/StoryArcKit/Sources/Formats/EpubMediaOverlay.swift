public import Foundation

public import StoryArcCore

/// The media overlay of an EPUB 3, read from the container and nowhere else.
///
/// `ebook-reader`, *Narration from media overlays*. Detection is by entry name, the track is
/// parsed by ``MediaOverlayParser`` (untrusted input, bounded), and the audio is copied out of
/// the container on demand. No reference reaches past the container, so nothing here can make a
/// network request. Android's `EpubMediaOverlay.kt` is the same code.
public extension EpubReader {

    /// More than this many SMIL files is not a book, it is an attack. The rest are ignored.
    static let maxOverlayFiles = 500
    /// One audio file, copied whole. A chapter of narration is a few tens of megabytes.
    static let maxOverlayAudioBytes: Int64 = 200 << 20

    /// Whether any entry is a SMIL file. Cheap: it reads no entry.
    var hasMediaOverlay: Bool { pathToEntry.keys.contains(where: MediaOverlayTrack.isSmil) }

    /// The narration, in reading order. Empty when there is none or none of it is usable.
    func mediaOverlay() async -> MediaOverlayTrack {
        var passages: [OverlayPassage] = []
        let files = pathToEntry.keys.filter(MediaOverlayTrack.isSmil).sorted().prefix(Self.maxOverlayFiles)
        for path in files {
            guard let entry = pathToEntry[path], !entry.isEncrypted,
                  entry.uncompressedSize <= Int64(MediaOverlayParser.maxBytes),
                  let data = try? await data(at: path) else { continue }
            passages += MediaOverlayParser.parse(data, at: path)
        }
        return MediaOverlayTrack(passages: passages, readingOrder: spine.map(\.href))
    }

    /// Copies one audio entry into `directory` and returns the file. Reuses a copy already there.
    ///
    /// - Throws: ``EpubError`` when the entry is missing, encrypted or larger than the cap.
    func overlayAudio(_ path: String, in directory: URL) async throws -> URL {
        guard let entry = pathToEntry[path], !entry.isEncrypted,
              entry.uncompressedSize <= Self.maxOverlayAudioBytes else {
            throw EpubError.malformed("no usable audio at \(path)")
        }
        let name = path.replacingOccurrences(of: "/", with: "_")
        let file = directory.appending(path: name)
        if FileManager.default.fileExists(atPath: file.path) { return file }
        // shortcut: reads the entry whole, bounded by the cap above. Stream it if the cap grows.
        let bytes = try await data(at: path)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try bytes.write(to: file, options: .atomic)
        return file
    }
}
