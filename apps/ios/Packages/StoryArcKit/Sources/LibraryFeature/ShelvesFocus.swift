import Foundation
import SwiftUI

/// Where the shelves screen opens: a Home heading carries its kind, so "Reading lists" lands on
/// the reading lists and not at the top (`collections-and-reading-lists`, task 5.3). Android's
/// `ShelvesFocus` is the twin.
///
/// The request is one transient key, written by Home and taken once by ``ShelvesView``. It sits
/// beside the file's other `UserDefaults` scalars so that neither view's stored properties grow.
enum ShelvesFocus: String {
    case collections, lists

    static let storageKey = "shelves.focus"

    /// The `id` ``ShelvesView`` puts on the section.
    var sectionID: String { "shelves-\(rawValue)" }

    func request(in defaults: UserDefaults = .standard) { defaults.set(rawValue, forKey: Self.storageKey) }

    /// The section asked for, if any. Reading it clears it, so the screen scrolls once.
    static func take(from defaults: UserDefaults = .standard) -> ShelvesFocus? {
        defer { defaults.removeObject(forKey: storageKey) }
        return defaults.string(forKey: storageKey).flatMap(ShelvesFocus.init(rawValue:))
    }
}

/// Scrolls a shelves `ScrollView` to the section Home asked for, once, when it appears.
struct ShelvesFocusScroll: ViewModifier {
    @State private var position: String?

    func body(content: Content) -> some View {
        content
            .scrollPosition(id: $position, anchor: .top)
            .onAppear { if let focus = ShelvesFocus.take() { position = focus.sectionID } }
    }
}
