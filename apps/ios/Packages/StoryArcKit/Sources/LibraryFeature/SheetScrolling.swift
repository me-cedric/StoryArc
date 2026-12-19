internal import SwiftUI

extension View {
    /// Keeps the foot of an add sheet, where Connect is, above the keyboard.
    ///
    /// The sheet's content scrolled, but it stayed where it was when the keyboard came up, so
    /// the keyboard covered Connect while the last field had the focus. Anchoring to the bottom
    /// when the visible size changes moves the content up by the keyboard's height.
    func scrollsAboveKeyboard() -> some View {
        defaultScrollAnchor(.bottom, for: .sizeChanges)
            .scrollDismissesKeyboard(.interactively)
    }
}
