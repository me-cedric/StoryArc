import Foundation
import Synchronization
import Testing

@testable import Formats

/// OPDS-PSE: a page stream is read through the same seam as an archive.
/// Android's `PageStreamArchiveTest` asserts the same cases.
@Suite("Page stream reading")
struct PageStreamArchiveTests {
    @Test func listsOnePagePerCountInOrder() {
        let archive = PageStreamArchive(pageCount: 3) { _ in Data() }
        #expect(archive.pages.count == 3)
        #expect(Set(archive.pages.map(\.id)).count == 3)
        #expect(archive.pages == PageOrdering.sorted(archive.pages))
        #expect(archive.coverPage == archive.pages.first)
    }

    @Test func fetchesOnlyThePageAsked() async throws {
        let asked = Mutex<[Int]>([])
        let archive = PageStreamArchive(pageCount: 5) { index in
            asked.withLock { $0.append(index) }
            return Data([UInt8(index)])
        }
        let data = try await archive.data(for: archive.pages[3])
        #expect(data == Data([3]))
        #expect(asked.withLock { $0 } == [3])
    }

    @Test func refusesAPageOverTheLimitAndKeepsTheOthers() async throws {
        let archive = PageStreamArchive(pageCount: 2) { index in
            index == 0 ? Data(count: PageStreamArchive.maxPageBytes + 1) : Data([1])
        }
        await #expect(throws: PageStreamError.tooLarge) { try await archive.data(for: archive.pages[0]) }
        #expect(try await archive.data(for: archive.pages[1]) == Data([1]))
    }

    @Test func aFailingPageFailsOnlyThatPage() async throws {
        struct Down: Error {}
        let archive = PageStreamArchive(pageCount: 2) { index in
            if index == 0 { throw Down() }
            return Data([9])
        }
        await #expect(throws: Down.self) { try await archive.data(for: archive.pages[0]) }
        #expect(try await archive.data(for: archive.pages[1]) == Data([9]))
    }

    @Test func aPageThatIsNotInTheListIsUnreadable() async {
        let archive = PageStreamArchive(pageCount: 1) { _ in Data([1]) }
        await #expect(throws: ComicArchiveError.unreadable) {
            try await archive.data(for: PageEntry(path: "0007"))
        }
    }

    @Test func aRegisteredSchemeOpensStraightToAnArchive() async throws {
        ComicArchiveOpener.registerArchive(scheme: "storyarc-test-stream") { _ in
            PageStreamArchive(pageCount: 2) { _ in Data([1]) }
        }
        let archive = try await ComicArchiveOpener.open(fileAt: URL(string: "storyarc-test-stream://x")!)
        #expect(archive.pages.count == 2)
    }
}
