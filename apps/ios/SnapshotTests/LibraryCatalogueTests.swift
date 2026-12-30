import Formats
@testable import LibraryFeature
import SwiftUI
import XCTest

@MainActor
final class LibraryCatalogueTests: XCTestCase {
    func testCatalogue01HomeWithContent() {
        // 98 per cent: the glass edge of the two Resume capsules draws in one of two ways from run
        // to run, and the two differ in 1.3 per cent of the pixels.
        assertCatalogue("01-home-with-content", delay: 1.5, precision: 0.98) {
            HomeScreen(model: CatalogueLibrary.model())
        }
    }

    func testCatalogue02HomeFirstRun() {
        assertCatalogue("02-home-first-run", delay: 1.0) {
            HomeScreen(model: CatalogueLibrary.model(entries: []))
        }
    }

    func testCatalogue03LibraryGrid() {
        assertCatalogue("03-library-grid", delay: 1.5) {
            LibraryView(model: CatalogueLibrary.model())
        }
    }

    /// `foldables-and-iphone-duo` 2.5: the outer display of an iPhone Duo.
    func testCatalogue03LibraryGridDuoOuter() {
        assertCatalogue("03-library-grid-duo-outer", delay: 1.5, largest: false, size: duoOuter) {
            LibraryView(model: CatalogueLibrary.model())
        }
    }

    func testCatalogue04LibraryList() {
        assertCatalogue("04-library-list", delay: 1.5) {
            LibraryView(model: CatalogueLibrary.model(layout: .list))
        }
    }

    /// `local-library`: titles that sit in iCloud Drive and are not on the device yet carry a
    /// small cloud mark, in the grid and in the list.
    func testCatalogue43LibraryGridNotOnDevice() {
        assertCatalogue("43-library-grid-not-on-device", delay: 1.5) {
            LibraryView(model: CatalogueLibrary.model(notOnDevice: [1, 4, 8]))
        }
    }

    func testCatalogue44LibraryListNotOnDevice() {
        assertCatalogue("44-library-list-not-on-device", delay: 1.5) {
            LibraryView(model: CatalogueLibrary.model(layout: .list, notOnDevice: [1, 4, 8]))
        }
    }

    func testCatalogue14SearchAtRest() {
        assertCatalogue("14-search-at-rest", delay: 1.5) {
            LibraryView(model: CatalogueLibrary.model(), surface: .search)
        }
    }

    func testCatalogue18LibrarySkippedNotice() {
        let one = SkippedPublications.Entry(name: "Broken Transfer.cbz", reason: .archiveUnreadable)
        assertCatalogue("18-library-skipped-notice", delay: 1.5) {
            LibraryView(model: CatalogueLibrary.model(skipped: [one]))
        }
    }

    func testCatalogue17LibraryAToZRail() {
        assertCatalogue("17-library-a-to-z-rail", delay: 1.5) {
            LibraryView(model: CatalogueLibrary.model(entries: CatalogueLibrary.alphabet))
        }
    }

    /// `collections-and-reading-lists`: Shelves is a sibling of the library, reached from the
    /// picker above the shelf. Android's entry 38 draws the same screen.
    func testCatalogue38ShelvesEmpty() {
        assertCatalogue("38-shelves-empty", delay: 1.5) {
            NavigationStack { ShelvesView(model: CatalogueLibrary.model(entries: [])) }
        }
    }

    /// `background-activity`: the list behind the indicator. Android's entries 39 to 42 draw the same four.
    private func job(_ kind: ActivityKind, _ title: String, _ step: String, _ progress: ActivityProgress,
                     _ state: ActivityState) -> ActivityJob {
        ActivityJob(id: title, kind: kind, title: title, step: step, progress: progress, state: state)
    }

    func testCatalogue39ActivityRunning() {
        let reading = job(.sourceRead, "Kavita", "Reading the library", .indeterminate, .running)
        assertCatalogue("39-activity-running", delay: 1.0) { ActivityList(jobs: [reading]) }
    }

    func testCatalogue40ActivitySeveral() {
        let jobs = [
            job(.sourceRead, "Kavita", "Reading the library", .indeterminate, .running),
            job(.downloads, "Downloads", "3 left", .fraction(0.4), .running)
        ]
        assertCatalogue("40-activity-several", delay: 1.0) { ActivityList(jobs: jobs) }
    }

    func testCatalogue41ActivityFailed() {
        var failed = job(.sourceRead, "Kavita", "The server does not answer", .indeterminate, .failed)
        failed.retryable = true
        assertCatalogue("41-activity-failed", delay: 1.0) { ActivityList(jobs: [failed]) }
    }

    func testCatalogue42ActivityWaiting() {
        let waiting = job(.librarySync, "Library sync", "The place does not answer", .indeterminate, .waiting)
        assertCatalogue("42-activity-waiting", delay: 1.0) { ActivityList(jobs: [waiting]) }
    }
}
