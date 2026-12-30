import Foundation
import Testing

@testable import LibraryFeature

import Persistence
import StoryArcCore

/// `kavita-server` 3.3: a chapter the download queue kept opens from its file, with no request.
/// The Android twin is the kept-offline case of `KavitaOpenFailureTest`.
@Suite("A chapter kept offline")
struct KeptChapterTests {
    private func stores() throws -> (KavitaProgressStore, DownloadStore) {
        let directory = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        let defaults = try #require(UserDefaults(suiteName: UUID().uuidString))
        return (
            KavitaProgressStore(defaults: defaults),
            DownloadStore(defaults: try #require(UserDefaults(suiteName: UUID().uuidString)), directory: directory)
        )
    }

    private func keep(_ state: Download.State, file: Bool) throws -> URL? {
        let (progress, downloads) = try stores()
        let download = Download(
            id: "kept-9004", title: "Issue #3", remote: try #require(URL(string: "https://example.test/x")),
            mediaType: "application/vnd.comicbook+zip", state: state
        )
        downloads.save(DownloadLibrary(downloads: [download]))
        progress.remember(
            KavitaOrigin(sourceId: "s", libraryId: 7, seriesId: 312, volumeId: 55, chapterId: 9004, pages: 1),
            for: download.id
        )
        let location = downloads.location(of: download)
        if file {
            try FileManager.default.createDirectory(
                at: location.deletingLastPathComponent(), withIntermediateDirectories: true
            )
            try Data("comic".utf8).write(to: location)
        }
        return keptChapterFile(chapterId: 9004, progress: progress, downloads: downloads)
    }

    @Test("A finished download of the chapter is its file")
    func kept() throws {
        let found = try keep(.finished, file: true)
        #expect(found != nil)
    }

    @Test("A chapter still arriving is not kept")
    func arriving() throws {
        #expect(try keep(.queued, file: true) == nil)
    }

    @Test("A record whose file is gone is not kept")
    func gone() throws {
        #expect(try keep(.finished, file: false) == nil)
    }

    @Test("A chapter this device never opened is not kept")
    func unknown() throws {
        let (progress, downloads) = try stores()
        #expect(keptChapterFile(chapterId: 1, progress: progress, downloads: downloads) == nil)
    }
}
