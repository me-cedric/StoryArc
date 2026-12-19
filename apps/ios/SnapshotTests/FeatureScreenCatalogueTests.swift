import Catalogue
@testable import EpubReaderFeature
import Foundation
import Kosync
@testable import LibraryFeature
@testable import ReaderFeature
import Persistence
@testable import SettingsFeature
import StoryArcCore
import SwiftUI
import XCTest

/// Screens of the changes of 2026-12: the catalogue entry with a page stream, the KOReader sync
/// form, Settings, Privacy and Reading, and the recap sheet. Fixture data, no network.
@MainActor
final class FeatureScreenCatalogueTests: XCTestCase {
    private struct Root<Content: View>: View {
        @State var settings = AppSettings()
        let content: (Binding<AppSettings>) -> Content
        var body: some View { content($settings) }
    }

    private func defaults() -> UserDefaults {
        UserDefaults(suiteName: "snapshots-\(UUID().uuidString)") ?? .standard
    }

    /// An entry that offers a comic as a stream and as a file (`opds-page-streaming` 4.4).
    func testCatalogue29CatalogueStreamActions() throws {
        let file = try XCTUnwrap(URL(string: "https://catalogue.example.test/comics/night-ferry-2.cbz"))
        let entry = OpdsEntry(
            id: "night-ferry-2", title: "Night Ferry 2", authors: ["Mara Voss"],
            summary: "A short fixture summary that runs to two lines, so the page shows how a description wraps.",
            acquisitions: [OpdsAcquisition(
                href: file, mediaType: "application/vnd.comicbook+zip", kind: .open, length: 31_000_000
            )],
            pageStream: OpdsPageStream(
                template: "https://catalogue.example.test/stream/{pageNumber}?width={maxWidth}", count: 48
            )
        )
        let queue = DownloadQueue(settings: { AppSettings() })
        assertCatalogue("29-catalogue-stream-actions") {
            NavigationStack {
                CatalogueDetailView(
                    entry: entry, credential: nil, client: OpdsClient(), queue: queue,
                    sourceID: UUID(), onOpen: { _, _ in }
                )
            }
        }
    }

    private func kosync(_ section: some View) -> some View {
        NavigationStack {
            List { section }
        }
    }

    /// The form with no account (`koreader-progress-sync` 3.4a).
    func testCatalogue33aKosyncNoAccount() {
        KosyncSync.accounts = KosyncAccountStore(
            defaults: defaults(), credentials: CredentialStore(service: "snapshots.kosync")
        )
        assertCatalogue("33a-kosync-no-account") { self.kosync(KosyncSettingsSection()) }
    }

    /// An account, and a server that did not answer: grey text, no red.
    func testCatalogue33bKosyncUnreachable() throws {
        let store = KosyncAccountStore(
            defaults: defaults(), credentials: CredentialStore(service: "snapshots.kosync")
        )
        let shown = try KosyncAccount(
            address: XCTUnwrap(URL(string: "http://192.168.1.20:5000")), user: "reader",
            key: KosyncAccount.key(forPassword: "unused"), deviceID: "snapshots"
        )
        // The status moves only through a check, so ask one that is refused at once.
        let refused = try KosyncAccount(
            address: XCTUnwrap(URL(string: "http://127.0.0.1:9")), user: "reader", key: shown.key, deviceID: "snapshots"
        )
        // Waited for here, not awaited: an async test holds the main actor and the section's task would not run.
        let checked = expectation(description: "check")
        Task { _ = await KosyncSync.check(refused); checked.fulfill() }
        wait(for: [checked], timeout: 10)
        XCTAssertEqual(KosyncSync.status, .unreachable)
        XCTAssertTrue(store.save(shown))
        defer { store.clear() }
        KosyncSync.accounts = store
        assertCatalogue("33b-kosync-unreachable", delay: 1) { self.kosync(KosyncSettingsSection()) }
    }

    /// 12 hours 40 minutes read, two books finished in 2026 and a streak of three days, on 2026-01-03.
    private var statistics: ReadingStatistics {
        let calendar = Calendar(identifier: .gregorian)
        let now = Date(timeIntervalSince1970: 1_767_225_600 + 2 * 86_400)
        let days = (0..<3).map {
            ReadingStatistics.dayKey(now.addingTimeInterval(-Double($0) * 86_400), calendar: calendar)
        }
        let seconds = Dictionary(uniqueKeysWithValues: days.map { ($0, 15_200) })
        return ReadingStatistics(
            secondsByDay: seconds, finishedAt: [now.addingTimeInterval(-86_400), now], now: now, calendar: calendar
        )
    }

    /// Privacy with the reading statistics rows (`reading-statistics` 2.4).
    func testCatalogue34SettingsPrivacy() {
        assertCatalogue("34-settings-privacy") {
            Root { settings in
                NavigationStack {
                    PrivacySettings(
                        settings: settings, readerStore: ReaderPreferences(defaults: self.defaults()),
                        fixedFigures: .init(cacheBytes: 594_000, historyBytes: 102_000, statistics: self.statistics)
                    )
                        .navigationTitle("Privacy")
                        .navigationBarTitleDisplayMode(.inline)
                }
            }
        }
    }

    /// The Reading group with the panel-by-panel row (`panel-by-panel-view` 5.3).
    func testCatalogue35SettingsReading() {
        assertCatalogue("35-settings-reading") {
            Root { settings in
                NavigationStack {
                    ReadingSettings(settings: settings, readerStore: ReaderPreferences(defaults: self.defaults()))
                        .navigationTitle("Reading")
                        .navigationBarTitleDisplayMode(.inline)
                }
            }
        }
    }

    private func recapModel(_ state: RecapState) -> EpubReaderModel {
        let url = URL(fileURLWithPath: "/fixtures/salt-and-lantern.epub")
        let model = EpubReaderModel(
            publication: Publication(
                identity: PublicationIdentity(normalizedPath: url.path), format: .epub,
                displayTitle: "Salt and Lantern", origin: .embedded
            ),
            url: url
        )
        model.recap = state
        return model
    }

    /// The recap a stub model returned, with the note that it covers only the latest part.
    func testCatalogue36aRecapSheet() {
        let text = "Ines keeps the lighthouse alone after her father leaves for the mainland. A trader arrives "
            + "with a sealed lantern and asks her to hold it until spring. She agrees, and finds the glass "
            + "is warm."
        let model = recapModel(.done(Recap(text: text, isPartial: true)))
        assertCatalogue("36a-recap-sheet") { RecapSheet(model: model, makesRecap: false) }
    }

    /// The sentence shown when the model made nothing.
    func testCatalogue36bRecapFailed() {
        let model = recapModel(.failed)
        assertCatalogue("36b-recap-failed") { RecapSheet(model: model, makesRecap: false) }
    }

    /// The menu a text selection gets in an EPUB, in the popover's place (`look-up-and-translate` 2.4).
    func testCatalogue37aEpubSelectionMenu() {
        assertCatalogue("37a-epub-selection-menu") {
            SelectionMenu(
                onHighlight: { _ in }, onNote: {}, onCopy: {}, onSearch: {}, onLookUp: {}, onTranslate: {}
            )
            .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14))
            .frame(maxHeight: .infinity)
        }
    }

    /// The same menu over a PDF page, which is white whatever the appearance.
    func testCatalogue37bPdfSelectionMenu() {
        assertCatalogue("37b-pdf-selection-menu") {
            ZStack(alignment: .bottom) {
                Color.white.ignoresSafeArea()
                PdfSelectionMenu(
                    text: "a sealed lantern", onHighlight: { _ in }, onNote: {}, onCopy: {}, onSearch: {},
                    onLookUp: {}, onTranslate: {}, onDismiss: {}
                )
                .padding(.bottom, 48)
            }
        }
    }
}
