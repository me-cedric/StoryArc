import Foundation
@testable import LibraryFeature
import SwiftUI
import XCTest

/// The sheets that add a WebDAV folder, a Komga server and an Audiobookshelf server, at rest:
/// nothing typed and no request made (`webdav-source` 2.5b, `komga-server` 3.4,
/// `audiobookshelf-server` 6.3). Numbers 30 to 32 are the ones the Android catalogue uses.
@MainActor
final class SourceSheetCatalogueTests: XCTestCase {
    func testCatalogue30AddWebDavSheet() {
        assertCatalogue("30-add-webdav-sheet") { WebDavSheet(connection: WebDavConnection(), onAdd: { _ in }) }
    }

    func testCatalogue31AddKomgaSheet() {
        assertCatalogue("31-add-komga-sheet") { KomgaSheet(connection: KomgaConnection(), onAdd: { _ in }) }
    }

    func testCatalogue32AddAudiobookshelfSheet() {
        assertCatalogue("32-add-audiobookshelf-sheet") {
            AudiobookshelfSheet(connection: AudiobookshelfConnection(), onAdd: { _ in })
        }
    }
}
