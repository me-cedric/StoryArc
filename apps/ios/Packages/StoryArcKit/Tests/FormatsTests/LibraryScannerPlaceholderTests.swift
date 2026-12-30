import Foundation
@testable import Formats
import StoryArcCore
import Testing

/// `local-library`, *Items that a provider has not downloaded*: iCloud Drive lists an item it holds
/// and the device does not as a hidden `.Name.ext.icloud` file. The scan lists it under its real
/// name, marked, and does not open it, because reading it would make the provider download it.
@Suite("Items a provider has not downloaded")
struct LibraryScannerPlaceholderTests {

    private func folder(_ names: [String]) throws -> URL {
        let url = FileManager.default.temporaryDirectory.appending(path: "placeholders-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        for name in names { try Data().write(to: url.appending(path: name)) }
        return url
    }

    @Test("A placeholder appears under its real name, marked, and is not dropped as hidden")
    func listed() async throws {
        let url = try folder([".Saga 01.cbz.icloud", ".Saga 02.epub.icloud", ".DS_Store"])
        defer { try? FileManager.default.removeItem(at: url) }

        let found = await LibraryScanner.scanAll(folderAt: url)

        #expect(found.map(\.displayTitle).sorted() == ["Saga 01", "Saga 02"])
        #expect(found.allSatisfy { $0.providerState == .notDownloaded })
        #expect(Set(found.map(\.format)) == [.cbz, .epub])
        #expect(found.allSatisfy { $0.identity.normalizedPath?.hasSuffix(".icloud") == false })
    }

    @Test("A name that is not a placeholder is not read as one")
    func names() {
        #expect(LibraryScanner.placeholderName(".Saga 01.cbz.icloud") == "Saga 01.cbz")
        #expect(LibraryScanner.placeholderName(".icloud") == nil)
        #expect(LibraryScanner.placeholderName(".hidden.cbz") == nil)
        #expect(LibraryScanner.placeholderName("Saga.icloud") == nil)
    }

    @Test("When the real file is there too, the placeholder is ignored")
    func realWins() throws {
        let url = try folder(["Saga 01.cbz", ".Saga 01.cbz.icloud"])
        defer { try? FileManager.default.removeItem(at: url) }

        let listing = try #require(LibraryScanner.contents(of: url))

        #expect(listing.files.map(\.lastPathComponent) == ["Saga 01.cbz"])
        #expect(listing.notOnDevice.isEmpty)
    }

    @Test("The reconcile listing sees a placeholder as the walk does")
    func listingAgrees() throws {
        let url = try folder([".Saga 01.cbz.icloud"])
        defer { try? FileManager.default.removeItem(at: url) }

        let entries = LibraryScanner.entries(in: url)

        #expect(entries.map { ($0.path as NSString).lastPathComponent } == ["Saga 01.cbz"])
    }
}
