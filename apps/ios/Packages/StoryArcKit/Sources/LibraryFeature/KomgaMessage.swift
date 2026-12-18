internal import Foundation

internal import Komga

/// Why a Komga server did not answer, in the reader's words rather than the enum's.
///
/// An unreachable server is a quiet sentence, not a failure of the app. A refused secret names
/// the action. Android's `KomgaMessage` says the same things.
enum KomgaMessage {
    static func of(_ error: any Error, source: String) -> String {
        if case KomgaError.unauthorized = error {
            return String(
                format: String(localized: "source.unauthorized.refused.body %@",
                               bundle: .module.inChosenLanguage, locale: .storyArc),
                source
            )
        }
        return String(
            format: String(localized: "source.offline.body %@", bundle: .module.inChosenLanguage, locale: .storyArc),
            source
        )
    }

    /// A read list or collection screen: a 404 there is a server without those routes, and
    /// nothing else is read as an old server.
    static func ofLists(_ error: any Error, source: String) -> String {
        if case KomgaError.routeMissing = error {
            return String(localized: "komga.lists.unsupported", bundle: .module.inChosenLanguage, locale: .storyArc)
        }
        return of(error, source: source)
    }
}
