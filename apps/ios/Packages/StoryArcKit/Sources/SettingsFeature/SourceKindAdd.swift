internal import StoryArcCore
internal import SwiftUI

/// How the four source kinds are named and drawn on this screen's own add button.
///
/// `SourceKind` lives in `StoryArcCore` and carries no resources, and a feature module never
/// depends on another: `SourcesSettings.symbol(for:)` maps the same four icons for its own
/// row and is `private` to that type, so this is its own copy rather than a shared one —
/// SF Symbols only, matching DESIGN.md §8, the same rule that function's own doc states.
extension SourceKind {
    var addSymbolName: String {
        switch self {
        case .localFolder: "folder"
        case .networkShare: "externaldrive.connected.to.line.below"
        case .opdsCatalog: "dot.radiowaves.up.forward"
        case .kavitaServer, .komgaServer: "server.rack"
        case .audiobookshelfServer: "headphones"
        }
    }

    var addLabelKey: LocalizedStringKey {
        switch self {
        case .localFolder: "sources.add.folder"
        case .networkShare: "sources.add.share"
        case .opdsCatalog: "sources.add.catalogue"
        case .kavitaServer: "sources.add.kavita"
        case .komgaServer: "sources.add.komga"
        case .audiobookshelfServer: "sources.add.audiobookshelf"
        }
    }
}
