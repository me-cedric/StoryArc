import Komga
import LibraryFeature
import Persistence
import StoryArcCore

extension StoryArcApp {
    /// Tells a Komga server where the reader got to, when the publication came from one. A
    /// failed send is held and goes on the next successful connection.
    func reportToKomga(_ publication: Publication?) async {
        guard let publication,
              let origin = komgaProgress.origin(of: publication.id),
              let recorded = try? await progress?.progress(for: publication.identity),
              let body = KomgaExchange.write(
                  position: recorded.position, isFinished: recorded.isFinished, pages: origin.pages
              )
        else { return }

        let address = library.registry.sources
            .first { $0.id.uuidString == origin.sourceId }
            .flatMap { KomgaSourcePage(source: $0, credentials: credentials)?.address }
        await KomgaSync.report(
            KomgaUnsent(origin: origin, page: body.page, completed: body.completed),
            to: address, in: komgaProgress, progress: progress
        )
    }
}
