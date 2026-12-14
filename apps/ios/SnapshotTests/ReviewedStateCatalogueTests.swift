import DesignSystem
import Foundation
@testable import LibraryFeature
import Persistence
@testable import SettingsFeature
@testable import ReaderFeature
import StoryArcCore
import SwiftUI
import UIKit
import XCTest

/// Screens that the UI and UX audit of 2026-12-07 changed and that the numbered catalogue does
/// not draw. They are not catalogue entries: `docs/designs/screen-catalogue.md` does not list them.
///
/// Not drawn: the offline source in its still-not-answering state. That state is a private
/// `@State` of `OfflineSource`, set after a tap on *Try again*, and a snapshot cannot tap.
@MainActor
final class ReviewedStateCatalogueTests: XCTestCase {
    func testRefusedSourceWithSignInAgain() {
        assertCatalogue("refused-source") {
            UnreachableSource(name: "Kavita at home", isRefused: true, onReconnect: {})
        }
    }

    func testOfflineSourceIdle() {
        assertCatalogue("offline-source") {
            OfflineSource(name: "Standard Ebooks", onRetry: {})
        }
    }

    func testEmptyComicBookmarkList() {
        assertCatalogue("comic-bookmarks-empty") {
            ComicBookmarkList(store: nil, publication: "none", onGo: { _ in })
        }
    }

    func testEmptyPdfMarkList() throws {
        let url = URL.temporaryDirectory.appending(path: "snapshots-\(UUID().uuidString).pdf")
        let bounds = CGRect(x: 0, y: 0, width: 612, height: 792)
        try UIGraphicsPDFRenderer(bounds: bounds).writePDF(to: url) { $0.beginPage() }
        let renderer = try PdfPageRenderer(url: url)
        let model = PdfTextModel(renderer: renderer, store: nil, publication: "none", title: "Sample")
        assertCatalogue("pdf-marks-empty") { PdfMarkList(model: model, onGo: { _ in }) }
    }

    func testReaderFailureWithTryAgain() {
        assertCatalogue("reader-failure") {
            ZStack {
                Color.black.ignoresSafeArea()
                ReaderFailure(message: "This file could not be opened.", onRetry: {})
            }
        }
    }

    private struct AppearanceRoot: View {
        @State var settings = AppSettings()
        var body: some View {
            NavigationStack { AppearanceSettings(settings: $settings, highlight: nil) }
        }
    }

    /// The appearance radio list: the system's inline `Picker`.
    func testAppearanceSettings() {
        assertCatalogue("appearance-settings") { AppearanceRoot() }
    }
}
