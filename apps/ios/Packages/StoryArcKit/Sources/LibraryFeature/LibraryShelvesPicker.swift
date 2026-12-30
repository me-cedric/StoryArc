internal import SwiftUI

internal import DesignSystem

/// Library and Shelves, side by side.
///
/// `collections-and-reading-lists`: a server's collections and reading lists used to be two
/// taps away, inside a menu on the shelf. A segmented control above the shelf makes them a
/// sibling of it. Shelves is *pushed* on the Library's stack, so the way back to Library is
/// the stack's own: this control only asks for it.
struct LibraryShelvesPicker: View {
    enum Place: Hashable { case library, shelves }

    let selected: Place
    /// Called when the reader picks Shelves from the Library. Picking the place already shown
    /// does nothing.
    var onShelves: () -> Void = {}

    @Environment(\.dismiss) private var dismiss
    @Environment(\.theme) private var theme

    var body: some View {
        Picker(selection: binding) {
            Text("library.title", bundle: .module).tag(Place.library)
            Text("shelves.title", bundle: .module).tag(Place.shelves)
        } label: {
            Text("shelves.title", bundle: .module)
        }
        .pickerStyle(.segmented)
        .padding(.horizontal, StoryArcSpace.gutter)
        .padding(.vertical, StoryArcSpace.sm)
        .background(theme.palette.surfaceCanvas)
    }

    private var binding: Binding<Place> {
        Binding(
            get: { selected },
            set: { place in
                guard place != selected else { return }
                if place == .shelves { onShelves() } else { dismiss() }
            }
        )
    }
}

extension View {
    /// The picker above the shelves list, with Shelves selected.
    func libraryShelvesPicker() -> some View {
        safeAreaInset(edge: .top, spacing: 0) { LibraryShelvesPicker(selected: .shelves) }
    }
}
