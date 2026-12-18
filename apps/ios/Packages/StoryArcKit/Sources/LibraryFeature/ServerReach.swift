internal import Foundation

internal import Catalogue
internal import Persistence
internal import StoryArcCore

/// Asks the servers that have their own client whether a saved source answers. Nil for any
/// other kind of source, so the caller goes on to the next kind.
enum ServerReach {
    static func state(
        of source: Source, credentials: CredentialStore?, pins: CertificatePins
    ) async -> SourceConnectionState? {
        if let page = KomgaSourcePage(source: source, credentials: credentials) {
            return await page.reach(pins: pins)
        }
        if let page = AudiobookshelfSourcePage(source: source, credentials: credentials) {
            return await page.reach(pins: pins)
        }
        return nil
    }
}
