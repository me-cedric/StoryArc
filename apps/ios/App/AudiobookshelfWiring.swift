import Foundation
import Audiobookshelf
import LibraryFeature
import Persistence
import StoryArcCore

extension StoryArcApp {
    /// The account of an Audiobookshelf source, by the source's id.
    var absAccount: (String) -> AudiobookshelfAccount? {
        { [library, credentials] sourceId in
            library.registry.sources.first { $0.id.uuidString == sourceId }
                .flatMap { AudiobookshelfSources.account(for: $0, credentials: credentials) }
        }
    }

    /// Asks the server where the reader got to, for a book downloaded from Audiobookshelf. Any
    /// other book has no origin note in its folder and is left alone.
    func pullFromAudiobookshelf(_ publication: Publication, at url: URL) async {
        audiobookshelf.accountFor = absAccount
        await audiobookshelf.opened(publication, at: url, progress: progress)
    }
}
