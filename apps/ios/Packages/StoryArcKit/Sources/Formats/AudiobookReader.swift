public import Foundation

internal import AVFoundation

public import Playback

/// Reads an audiobook's parts, from one file or from a folder of them.
///
/// **The chapter call needs the asset's own locale, and that is not obvious.**
/// `design.md` names `AVAsset.loadChapterMetadataGroups(bestMatchingPreferredLanguages:)`,
/// which is the right method — but the obvious argument, the reader's preferred languages,
/// returns **nothing** for either chaptered fixture. Both `chaptered.m4b` and
/// `id3-chapters.mp3` declare their chapter titles under the `und` locale, so
/// `["en"]` matches none of them and the book looks unchaptered. Measured on 2026-09-01
/// against both fixtures: `availableChapterLocales` answers `["und"]`, `["en"]` yields 0
/// groups, and the asset's own identifiers yield 3.
///
/// So the asset is asked what languages it has before it is asked for its chapters. Nothing
/// in the API's shape suggests it and nothing in a build would have caught it — a book with
/// three chapters would simply have opened as one long part.
public enum AudiobookReader {

    /// The parts of a single audio file: its chapter markers, or the whole of it.
    public static func read(fileAt url: URL) async -> Audiobook {
        let asset = AVURLAsset(url: url)
        let chapters = await chapters(of: asset, in: url)
        if !chapters.isEmpty { return Audiobook(parts: chapters, unreadablePartCount: 0) }

        // No markers. `publication-formats` requires the whole of the file to stand in for
        // a chapter — "nothing is reported as missing, because an unchaptered audiobook is
        // a normal audiobook" — so this is one unnamed part, never an empty list.
        let whole = AudiobookPart(url: url, title: nil, start: 0, duration: await seconds(of: asset))
        return Audiobook(parts: [whole], unreadablePartCount: 0)
    }

    /// The parts of a folder of audio files, in playing order.
    ///
    /// The ordering rule is the one that makes a folder of images one comic, so `part10`
    /// follows `part2`. An entry that will not load is counted rather than skipped silently.
    public static func read(folderAt url: URL) async -> Audiobook {
        let entries = (try? FileManager.default.contentsOfDirectory(atPath: url.path)) ?? []
        let names = entries
            .filter { PageOrdering.isCandidateEntry(path: $0) }
            .filter { FolderKind.audioExtensions.contains(($0 as NSString).pathExtension.lowercased()) }
            .sorted(by: PageOrdering.naturalCompare)

        let layout = ServerLayout.read(from: url)

        // A download is kept in a folder of its own, so a downloaded M4B arrives here as a
        // folder of one file. Its chapter markers are still its chapters.
        if names.count == 1 {
            let file = url.appending(path: names[0])
            // A server that listed chapters for the book is the authority on them.
            if let marks = layout.chapters, !marks.isEmpty {
                let parts = marks.map {
                    AudiobookPart(url: file, title: $0.title, start: $0.start, duration: $0.end - $0.start)
                }
                return Audiobook(parts: parts, unreadablePartCount: 0)
            }
            let chapters = await chapters(of: AVURLAsset(url: file), in: file)
            if !chapters.isEmpty { return Audiobook(parts: chapters, unreadablePartCount: 0) }
        }

        var parts: [AudiobookPart] = []
        var unreadable = 0
        // A title for each file, when the server named them and the count agrees with the files.
        let titles = layout.partTitles?.count == names.count ? layout.partTitles : nil
        for (index, name) in names.enumerated() {
            let file = url.appending(path: name)
            guard let seconds = await seconds(of: AVURLAsset(url: file)) else {
                unreadable += 1
                continue
            }
            parts.append(AudiobookPart(url: file, title: titles?[index], start: 0, duration: seconds))
        }
        return Audiobook(parts: parts, unreadablePartCount: unreadable)
    }

    /// Reads the chapter markers, in the locale the file actually used. See the type's note.
    private static func chapters(of asset: AVURLAsset, in url: URL) async -> [AudiobookPart] {
        guard let locales = try? await asset.load(.availableChapterLocales), !locales.isEmpty else {
            return []
        }
        guard let groups = try? await asset.loadChapterMetadataGroups(
            bestMatchingPreferredLanguages: locales.map(\.identifier)
        ) else { return [] }

        var parts: [AudiobookPart] = []
        for group in groups {
            var title: String?
            if let item = group.items.first(where: { $0.commonKey == .commonKeyTitle }) {
                title = try? await item.load(.stringValue)
            }
            parts.append(
                AudiobookPart(
                    url: url,
                    title: title,
                    start: group.timeRange.start.seconds,
                    duration: group.timeRange.duration.seconds
                )
            )
        }
        return parts
    }

    /// How long an asset runs, or `nil` when it cannot be read at all.
    ///
    /// A zero-length or non-finite duration counts as unreadable: a file the decoder
    /// accepted and can play none of is a part that was lost, not a part of no length.
    private static func seconds(of asset: AVURLAsset) async -> TimeInterval? {
        guard let duration = try? await asset.load(.duration) else { return nil }
        let seconds = duration.seconds
        guard seconds.isFinite, seconds > 0 else { return nil }
        return seconds
    }
}

/// What a server-downloaded book's folder says about its own parts, from the note the app wrote
/// beside the audio. Formats knows the file and two of its fields, and nothing of the server.
private struct ServerLayout: Decodable {
    struct Chapter: Decodable { let title: String; let start: Double; let end: Double }

    static let fileName = "storyarc-audiobookshelf.json"

    let chapters: [Chapter]?
    let partTitles: [String]?

    static func read(from folder: URL) -> ServerLayout {
        (try? Data(contentsOf: folder.appending(path: fileName)))
            .flatMap { try? JSONDecoder().decode(ServerLayout.self, from: $0) }
            ?? ServerLayout(chapters: nil, partTitles: nil)
    }
}
