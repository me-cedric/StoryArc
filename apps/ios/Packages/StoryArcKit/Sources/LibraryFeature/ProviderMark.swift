internal import SwiftUI

internal import DesignSystem

/// A publication a file provider has listed and not yet downloaded.
///
/// `local-library`, *Items that a provider has not downloaded*: the item is on the shelf, and
/// the cover says it is not on this device. It takes the corner ``OnDeviceMark`` uses, because
/// the two facts exclude each other — an item the provider holds is by definition not one the
/// app's own store holds — so `library-browsing`'s cap of two marks stays unbroken.
///
/// Neutral material, not the downloaded green: a reader has done nothing wrong, and this is
/// not an error.
struct ProviderMark: View {
    var body: some View {
        Image(systemName: "icloud.and.arrow.down")
            .symbolRenderingMode(.hierarchical)
            .foregroundStyle(.primary)
            .textRole(.subheadline)
            .padding(StoryArcSpace.xs)
            .background(.regularMaterial, in: .circle)
            .padding(StoryArcSpace.xs)
            // Announced by the cell, which already names the publication this belongs to.
            .accessibilityHidden(true)
    }
}
