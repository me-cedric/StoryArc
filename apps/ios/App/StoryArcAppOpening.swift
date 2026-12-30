import Foundation
import LibraryFeature
import StoryArcCore

extension StoryArcApp {
    /// Opens a publication: a reader for a comic or a book, the player for an audiobook.
    ///
    /// **One seam, so every way in agrees.** A publication reaches the app from the shelf,
    /// from a quick action, from a file another app handed over and from the end of the
    /// previous issue, and each of those used to build a `ReadingSelection` itself. An
    /// audiobook opened that way would have been handed to a comic reader, which is the
    /// defect `publication-formats` describes as opening "in the player rather than in a
    /// reader".
    ///
    /// It asks `format.isAudio` rather than listing the audio formats, so a format added
    /// later cannot miss this branch.
    func open(_ publication: Publication, at url: URL) {
        // A provider's item the device does not hold yet is fetched first, as a job on the
        // activity list, and opened when it arrives. See `ProviderFetch`.
        guard publication.providerState == nil else {
            Task {
                switch await library.openProviderItem(publication) {
                case let .opened(row, file): open(row, at: file)
                case let .failed(reason): nextEntryFailure = reason
                }
            }
            return
        }
        guard !publication.format.isAudio else {
            listen(to: publication, at: url)
            return
        }
        // A Komga book's server position first, so the reader opens where another device stopped.
        guard komgaProgress.origin(of: publication.identity) != nil else { return present(publication, at: url) }
        Task {
            await pullFromKomga(publication)
            present(publication, at: url)
        }
    }

    private func present(_ publication: Publication, at url: URL) {
        let selection = ReadingSelection(publication: publication, url: url)
        reading = selection
        dismissed = selection
    }
}
