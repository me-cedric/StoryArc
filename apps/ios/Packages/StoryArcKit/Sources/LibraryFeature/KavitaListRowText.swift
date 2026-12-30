import SwiftUI

import Kavita
import StoryArcCore

/// What a reading-list row says about itself: its read state, the line under its title, and
/// the sentence a screen reader gets. Split from ``KavitaListView`` at the line where the view
/// stopped being a view and became words.
extension KavitaListView {
    /// The state of one row, or `.unknown` for an entry the server has not heard of.
    func progress(_ row: ShelfEntry) -> ServerListProgress.State {
        guard let entry = items.first(where: { String($0.chapterId) == row.id }) else {
            return .unknown
        }
        return ServerListProgress.of(pagesRead: entry.pagesRead, pagesTotal: entry.pagesTotal)
    }

    /// The series and the read state, joined, or nil when there is neither to draw.
    ///
    /// An unread entry carries no badge, as an unread publication carries none in the
    /// library. It says so in ``said(index:row:)`` instead.
    func beneath(_ row: ShelfEntry) -> String? {
        let entry = items.first(where: { String($0.chapterId) == row.id })
        let series = entry?.seriesName.flatMap { $0 == entry?.displayName ? nil : $0 }
        let drawn: String? = switch progress(row) {
        case .finished:
            String(localized: "library.readState.finished", bundle: .module.inChosenLanguage, locale: .storyArc)
        case let .part(percent):
            String(localized: "library.cell.progress \(percent)", bundle: .module.inChosenLanguage, locale: .storyArc)
        case .unread, .unknown:
            nil
        }
        let parts = [series, drawn].compactMap { $0 }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    /// What the row is to a reader who cannot see it: its place in the order, what it is,
    /// and its read state in the library's own words — including "Unread", which is the one
    /// state with nothing to look at.
    func said(index: Int, row: ShelfEntry) -> String {
        var parts = ["\(index + 1).", row.title]
        if let beneath = beneath(row) {
            parts.append(beneath)
        } else if progress(row) == .unread {
            parts.append(
                String(localized: "library.readState.unread", bundle: .module.inChosenLanguage, locale: .storyArc)
            )
        }
        return parts.joined(separator: " ")
    }
}
