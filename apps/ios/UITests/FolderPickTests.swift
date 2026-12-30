import XCTest

/// `device-walk-fixes-and-activity` 4.5: a folder picked in Files is added as a folder, not
/// handed to the single-file importer.
///
/// On a phone, picking a directory reached the file importer and the reader saw "Cannot open
/// this file", then imported comics one by one. This walk picks the `Corpus` folder that
/// `node scripts/corpus.mjs --simulator <udid>` writes into the app's Documents, from the
/// system picker (`On My iPhone` > `StoryArc` > `Corpus`), and asserts that no refusal appears
/// and that the folder is a library.
///
/// A simulator cannot reach iCloud Drive, so the placeholder half of the change is covered by
/// `LibraryScannerPlaceholderTests` and `ProviderFetchTests`, and by task 4.6 on a device.
///
/// Run one class: `-only-testing:StoryArcUITests/FolderPickTests`.
@MainActor
final class FolderPickTests: XCTestCase {

    override nonisolated func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    func testPickingAFolderAddsItAsAFolder() throws {
        // The device's own registry, not an injected one: a launch argument outranks what the
        // app stores, so an injected registry would hide the folder this walk adds.
        let app = sweepLaunch()
        try openSettings(in: app)
        try XCTUnwrap(control("Your libraries", in: app), "No libraries row.").tap()
        try removeCorpus(in: app)
        addTeardownBlock { [self] in try? removeCorpus(in: app) }
        try XCTUnwrap(hittable("Add a library", in: app), "No Add a library menu.").tap()
        try XCTUnwrap(hittable("Files and folders", in: app), "No Files and folders row.").tap()

        // The picker is drawn by another process but answers this app's queries. It opens on
        // Recents the first time, and on the tab it was left at after that.
        let open = app.buttons["Open"].firstMatch
        XCTAssertTrue(open.waitForExistence(timeout: 15), "The system picker did not open. \(labels(in: app))")
        let browse = app.buttons.matching(NSPredicate(format: "label == 'Browse'")).firstMatch
        XCTAssertTrue(browse.waitForExistence(timeout: 8), "The picker has no Browse tab. \(labels(in: app))")
        if !browse.isSelected { browse.tap() }
        try reachCorpus(in: app)
        open.tap()
        XCTAssertTrue(open.waitForNonExistence(timeout: 10), "The picker stayed open after Open. \(labels(in: app))")

        hold(3)
        let refusal = app.alerts.firstMatch
        XCTAssertFalse(refusal.exists, "A refusal came up: \(refusal.label) \(labels(in: app))")
        XCTAssertFalse(app.staticTexts["Cannot open this file"].exists, "The folder reached the file importer.")

        // The folder is a library of its own. Not asserted on the count: the corpus lies inside
        // the app's own Documents, whose titles the `On this device` library already holds.
        let row = corpusRow(in: app)
        XCTAssertTrue(scrollTo(row, in: app, swipes: 6), "The folder did not become a library. \(labels(in: app))")
    }

    /// Brings the picker to the `Corpus` folder from wherever it was left: it remembers the
    /// last place it was used, so it may open at the root, in `StoryArc`, or already inside.
    private func reachCorpus(in app: XCUIApplication) throws {
        let corpus = app.cells.matching(NSPredicate(format: "label BEGINSWITH 'Corpus, Folder'")).firstMatch
        let storyArc = app.cells.matching(NSPredicate(format: "label BEGINSWITH 'StoryArc, Folder'")).firstMatch
        let inside = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Corpus, Actions Menu'")).firstMatch
        if !corpus.waitForExistence(timeout: 3), !inside.exists, storyArc.waitForExistence(timeout: 5) {
            storyArc.tap()
            hold(1)
        }
        if corpus.waitForExistence(timeout: 5) {
            corpus.tap()
            hold(1)
        } else {
            XCTAssertTrue(inside.exists, "The picker shows no Corpus folder. \(labels(in: app))")
        }
    }

    /// The `Corpus` library row. It lies below Sync and the list is lazy, so it exists only
    /// once scrolled into view.
    private func corpusRow(in app: XCUIApplication) -> XCUIElement {
        let named = NSPredicate(format: "label MATCHES %@", "Corpus, [0-9]+ titles?, .*")
        return app.buttons.matching(named).firstMatch
    }

    /// Removes a `Corpus` library left by an earlier run, so the walk starts from none and
    /// the row it finds afterwards is the one this pick added. Ends at the top of the page.
    private func removeCorpus(in app: XCUIApplication) throws {
        let row = corpusRow(in: app)
        defer { for _ in 0..<6 { app.swipeDown() } }
        guard scrollTo(row, in: app, swipes: 6) else { return }
        row.tap()
        _ = scrollTo(app.buttons["Remove"], in: app, swipes: 4)
        try XCTUnwrap(hittable("Remove", in: app, timeout: 8), "The Corpus page offers no Remove row.").tap()
        let confirm = app.buttons.matching(NSPredicate(format: "label == 'Remove'")).allElementsBoundByIndex.last
        try XCTUnwrap(confirm, "Remove raised no confirmation.").tap()
        XCTAssertTrue(
            app.navigationBars["Your libraries"].waitForExistence(timeout: 10),
            "Remove did not return to the libraries. \(labels(in: app))"
        )
    }

    private func labels(in app: XCUIApplication) -> [String] {
        app.staticTexts.allElementsBoundByIndex.prefix(30).map(\.label)
    }
}
