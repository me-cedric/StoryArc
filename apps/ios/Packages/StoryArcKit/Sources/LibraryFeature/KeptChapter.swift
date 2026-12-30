internal import Foundation
internal import Persistence
internal import StoryArcCore

/// The file of a chapter this device keeps offline, or nil.
///
/// A chapter the download queue finished is a publication this device has opened under its own
/// id, so ``KavitaProgressStore`` names it by chapter. Opening it again asks the server for
/// nothing. The Android twin is `keptChapterFile`.
func keptChapterFile(
    chapterId: Int,
    progress: KavitaProgressStore,
    downloads: DownloadStore
) -> URL? {
    guard let id = progress.publication(forChapter: chapterId),
          let kept = downloads.library().finished.first(where: { $0.id == id })
    else { return nil }
    let file = downloads.location(of: kept)
    return FileManager.default.fileExists(atPath: file.path) ? file : nil
}
