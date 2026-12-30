import Foundation

internal import Kavita
internal import StoryArcCore

/// Where a fetched chapter is written, named for what it actually is.
///
/// `kavita-server` serves comics and books from the same endpoint, and the reader the app
/// opens is chosen by the file's format. Writing every chapter as `.cbz` sent an EPUB to the
/// comic reader, which spun for ever on a file it could not page.
/// Where a chapter fetched from a server is kept while it is read.
///
/// The chapter's id is the *directory* and the name is the publication's own. It used to be
/// the other way round, and `chapter-5.cbz` was then the only name anything downstream had:
/// the indexer reads a series out of a filename, so every chapter of one series landed on a
/// shelf of its own, and `comic-reader`'s "applies to the series" applied to one chapter.
/// The id still makes the path unique; it no longer has to be the name as well.
func kavitaCacheFile(chapterId: Int, mediaType: String?, named: String? = nil) -> URL? {
    let directory = URL.cachesDirectory
        .appending(path: "Kavita", directoryHint: .isDirectory)
        .appending(path: String(chapterId), directoryHint: .isDirectory)
    guard (try? FileManager.default.createDirectory(
        at: directory,
        withIntermediateDirectories: true
    )) != nil else { return nil }

    let format = mediaType.flatMap(PublicationFormat.init(mediaType:))
    let ext = format.map { String(describing: $0).lowercased() } ?? "cbz"
    // A path separator in a server's title would make a directory rather than a name.
    let stem = (named?.replacingOccurrences(of: "/", with: "-")).flatMap {
        $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : $0
    } ?? "chapter-\(chapterId)"
    return directory.appending(path: "\(stem).\(ext)")
}

/// A chapter's file in the cache, when one finished arriving on an earlier try.
///
/// Both routes to a chapter, a reading list and its series, share this: whichever wrote the
/// file first named it, and the other opens that file, so one chapter is one path, one
/// publication id and one reading position. A file only gets its name once the whole body is
/// on disk, so one that exists is whole.
func kavitaCachedChapter(chapterId: Int) -> URL? {
    let directory = URL.cachesDirectory
        .appending(path: "Kavita", directoryHint: .isDirectory)
        .appending(path: String(chapterId), directoryHint: .isDirectory)
    let files = (try? FileManager.default.contentsOfDirectory(
        at: directory,
        includingPropertiesForKeys: [.fileSizeKey]
    )) ?? []
    return files
        .filter { $0.pathExtension != "part" }
        .filter { ((try? $0.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0) > 0 }
        .min { $0.lastPathComponent < $1.lastPathComponent }
}

/// The chapter's file: the one already in the cache, or the body streamed to disk.
///
/// Streamed rather than held in memory, and moved to its final name only when whole. Throws
/// why it could not, for ``EntryFailure`` to name.
func fetchKavitaChapter(
    _ chapterId: Int,
    from client: KavitaClient,
    named: String?,
    onProgress: (@Sendable (Int64, Int64) -> Void)? = nil
) async throws -> URL {
    if let cached = kavitaCachedChapter(chapterId: chapterId) { return cached }
    guard let part = kavitaCacheFile(chapterId: chapterId, mediaType: nil, named: "chapter-\(chapterId)")?
        .deletingPathExtension().appendingPathExtension("part")
    else { throw CocoaError(.fileWriteUnknown) }
    let mediaType = try await client.chapterToFile(chapterId, to: part, onProgress: onProgress)
    guard let target = kavitaCacheFile(
        chapterId: chapterId,
        mediaType: mediaType,
        named: named.map { "\($0) \(chapterId)" }
    ) else { throw CocoaError(.fileWriteUnknown) }
    try? FileManager.default.removeItem(at: target)
    try FileManager.default.moveItem(at: part, to: target)
    return target
}
