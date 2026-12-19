import Komga
import LibraryFeature
import Persistence
import StoryArcCore

extension StoryArcApp {
    /// The address of the Komga source a book came from, when the registry still holds it.
    private func komgaAddress(of origin: KomgaOrigin) -> KomgaAddress? {
        library.registry.sources
            .first { $0.id.uuidString == origin.sourceId }
            .flatMap { KomgaSourcePage(source: $0, credentials: credentials)?.address }
    }

    /// Takes the server's position for a book that has a Komga origin, before the reader reads it.
    func pullFromKomga(_ publication: Publication) async {
        guard let progress, let origin = komgaProgress.origin(of: publication.identity) else { return }
        await komga.opened(
            publication.identity, to: komgaAddress(of: origin), in: komgaProgress, into: progress
        )
    }

    /// Tells a Komga server where the reader got to, when the publication came from one. A
    /// failed send is held and goes on the next successful connection.
    func reportToKomga(_ publication: Publication?) async {
        guard let publication, let origin = komgaProgress.origin(of: publication.identity) else { return }
        await komga.closed(
            publication.identity, to: komgaAddress(of: origin), in: komgaProgress, progress: progress
        )
    }
}
