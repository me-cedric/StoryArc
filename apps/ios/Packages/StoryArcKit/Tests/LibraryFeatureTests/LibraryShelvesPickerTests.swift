import Testing

@testable import LibraryFeature

/// `collections-and-reading-lists`: a server's collections and reading lists are reached from
/// the Library itself, not through a menu. The picker is the entry point on both screens.
///
/// **This reads source text**, as `BulkSelectionChromeTests` does and for the same reason:
/// `swift test` runs on the host and cannot compose a window. It sees the modifier that would
/// make the screen wrong, not the pixel.
@Suite("Library and Shelves are one tap apart")
struct LibraryShelvesPickerTests {
    private static let picker = LibraryFeatureSource.code(of: "Sources/LibraryFeature/LibraryShelvesPicker.swift")
    private static let library = LibraryFeatureSource.code(of: "Sources/LibraryFeature/LibraryView.swift")
    private static let shelves = LibraryFeatureSource.code(of: "Sources/LibraryFeature/ShelvesView.swift")

    @Test("The picker names both places and is a segmented control")
    func pickerNamesBothPlaces() {
        #expect(Self.picker.contains("\"library.title\""))
        #expect(Self.picker.contains("\"shelves.title\""))
        #expect(Self.picker.contains(".pickerStyle(.segmented)"))
    }

    @Test("The shelf offers the picker on the shelf surface, and opens the shelves list from it")
    func libraryMountsIt() {
        #expect(Self.library.contains("LibraryShelvesPicker(selected: .library)"))
        #expect(Self.library.contains("isShowingShelves = true"))
    }

    @Test("The shelves list offers the picker and leaves by going back")
    func shelvesMountsIt() {
        #expect(Self.shelves.contains(".libraryShelvesPicker()"))
        #expect(Self.picker.contains("dismiss()"))
    }
}
