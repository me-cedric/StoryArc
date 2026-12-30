import Foundation
import Testing

import Persistence
import StoryArcCore
@testable import ReaderFeature

/// `reading-progress`: a publication reopens on the page it was left on. The UI walk
/// `ReadingContinuityUITests` proves it on a device; this is the same property held by the
/// model on the host, through the same store.
@MainActor
@Suite("Reader resumes")
struct ReaderResumeTests {
    private static let location: URL = {
        var dir = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
        while dir.path != "/" {
            let candidate = dir.appending(path: "packages/test-fixtures")
            if FileManager.default.fileExists(atPath: candidate.appending(path: "manifest.json").path) {
                return candidate.appending(path: "comics")
            }
            dir = dir.deletingLastPathComponent()
        }
        fatalError("fixture corpus not found above \(#filePath)")
    }()

    private func model(
        _ store: ProgressStore, file: String = "natural-sort.cbz", format: PublicationFormat = .cbz
    ) -> ReaderModel {
        let url = Self.location.appending(path: file)
        return ReaderModel(
            publication: Publication(
                identity: PublicationIdentity(normalizedPath: url.path),
                format: format,
                displayTitle: file,
                origin: .inferred
            ),
            url: url,
            progress: store
        )
    }

    @Test("A page turned in one reader is the page the next reader opens on")
    func theNextReaderOpensWhereTheLastLeftOff() async throws {
        let store = try ProgressStore.inMemory()
        let first = model(store)
        await first.open(maxPixelSize: 256)
        await first.go(to: 2)

        let second = model(store)
        await second.open(maxPixelSize: 256)

        #expect(second.currentIndex == 2, "reopened on \(second.currentIndex)")
        #expect(second.openCount == 1, "the pager is told once, after the resume has landed")
    }

    /// Task 25.5: the PDF open path settles `openCount` too, and no test held it.
    @Test("A PDF reopens on the page it was left on, and the pager is told once")
    func aPdfReopensWhereItWasLeft() async throws {
        let store = try ProgressStore.inMemory()
        let first = model(store, file: "text-pages.pdf", format: .pdf)
        await first.open(maxPixelSize: 256)
        await first.go(to: 1)

        let second = model(store, file: "text-pages.pdf", format: .pdf)
        await second.open(maxPixelSize: 256)

        #expect(second.currentIndex == 1, "reopened on \(second.currentIndex)")
        #expect(second.openCount == 1, "the pager is told once, after the resume has landed")
    }

    /// The pages are visible before the recorded position is read, so a turn made in that gap
    /// is newer than the record. The resume must not put the reader back (the macOS reader walk
    /// `jumpAndBack` failed on a slow runner for exactly this).
    @Test("A turn made while the resume is still being read is kept")
    func aTurnBeforeTheResumeLandsIsKept() async throws {
        let store = try ProgressStore.inMemory()
        let first = model(store)
        await first.open(maxPixelSize: 256)
        await first.go(to: 3)

        let second = model(store)
        let opening = Task { await second.open(maxPixelSize: 256) }
        while second.pages.isEmpty { await Task.yield() }
        await second.go(to: 1)
        await opening.value

        #expect(second.currentIndex == 1, "the resume moved the reader to \(second.currentIndex)")
    }
}
