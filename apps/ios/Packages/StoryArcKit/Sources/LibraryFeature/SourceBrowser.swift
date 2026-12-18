public import SwiftUI

internal import Catalogue
internal import Komga
public import Persistence
public import StoryArcCore

/// The way in to one catalogue, server or share.
///
/// Extracted from `LibraryView` because a wide window reaches it through a sidebar
/// selection and a narrow one through a pushed destination, and two copies of a
/// four-way branch is how one of them ends up showing the wrong browser.
///
/// Three kinds of server, three browsers, one door out: whatever is opened goes to the
/// same reader a local publication does.
public struct SourceBrowser: View {
    let source: Source
    /// `library-browsing`'s *A publication's actions wherever it is drawn* names "a server's
    /// own browser" among the places — carried down to the OPDS and Kavita browsers so a row
    /// this device has already indexed can offer the same menu the unified library does.
    let model: LibraryModel
    let pins: CertificatePins
    let credentials: CredentialStore
    let kavitaProgress: KavitaProgressStore
    var komgaProgress = KomgaProgressStore()
    let lists: [ServerShelf]

    /// What this source has already contributed to the library, which a Kavita search
    /// joins its issues from. See ``KavitaIssues``.
    var publications: [Publication] = []

    let onOpen: (Publication, URL) -> Void

    /// A term the reader has already typed, for a server that can answer it itself.
    ///
    /// `kavita-server` asks for a search within a Kavita source to reach the server. The
    /// library's own field filters the local index; this is what carries the question across
    /// when the reader takes the offer.
    var searching: String = ""

    /// Asks this source again. Handed in because the registry belongs to the model and a
    /// browser has no business holding one.
    var onRetry: () async -> Void = {}

    @Environment(\.reconnectSource) private var reconnectSource

    public var body: some View {
        // A source that is not answering is not opened into a browser that will fail: it
        // would fetch, wait, and land on an empty list with nothing to say why. `sources`
        // promises "cached contents remain browsable", and for a server there are none —
        // saying so is the amended scenario, and the honest thing besides.
        if case .unreachable = source.state {
            OfflineSource(name: source.displayName, onRetry: onRetry)
        } else if case .unauthorized = source.state {
            // `kavita-server`: a revoked key marks the source `unauthorized` "with an
            // explanation and an action to enter a new key". The marking and the action both
            // existed -- `SourceDiagnosis` offers `reconnect`, and it re-opens the sheet the
            // source was added through -- and this branch is the explanation, which did not:
            // the key is still in the keychain, so a page could be built, so the browser was
            // opened and every request in it failed one after another.
            //
            // Refused only where there was a secret to refuse. An imported source arrives with
            // none (`library-portability`), and "refused the sign-in StoryArc had" would be
            // untrue of it: it asks for the secret once, and says nobody has stored one here.
            UnreachableSource(
                name: source.displayName,
                isRefused: source.credentialReference != nil,
                onReconnect: reconnectSource.map { reconnect in { reconnect(source) } }
            )
        } else if let page = CataloguePage(source: source, credentials: credentials) {
            CatalogueBrowserView(
                title: page.title,
                url: page.url,
                credential: page.credential,
                pins: pins,
                sourceID: page.sourceID,
                model: model,
                onOpen: onOpen
            )
        } else if let page = WebDavPage(source: source, credentials: credentials) {
            WebDavBrowserView(
                title: page.title,
                address: page.address,
                sourceID: source.id,
                pins: pins,
                onOpen: onOpen
            )
        } else if let page = SmbPage(source: source, credentials: credentials) {
            SmbBrowserView(
                title: page.title,
                address: page.address,
                path: page.address.path,
                onOpen: { publication, url in onOpen(publication.filed(under: source.id), url) }
            )
        } else if let page = KavitaPage(source: source, credentials: credentials) {
            KavitaBrowserView(
                title: page.title,
                address: page.address,
                sourceId: page.id,
                store: kavitaProgress,
                model: model,
                lists: lists,
                publications: publications,
                searching: searching,
                onOpen: onOpen
            )
        } else if let page = KomgaSourcePage(source: source, credentials: credentials) {
            KomgaBrowserView(
                source: source,
                address: page.address,
                store: komgaProgress,
                progress: model.progressStore,
                onOpen: onOpen
            )
        } else if let page = AudiobookshelfSourcePage(source: source, credentials: credentials) {
            AudiobookshelfBrowserView(source: source, account: page.account, onOpen: onOpen)
        } else {
            // No page could be built, which means the secret this source needs is not in
            // the keychain any more. Saying so beats the blank screen this used to push —
            // a screen with nothing on it and no way to tell whether the server was slow
            // or the app was broken.
            UnreachableSource(
                name: source.displayName,
                onReconnect: reconnectSource.map { reconnect in { reconnect(source) } }
            )
        }
    }
}

public extension EnvironmentValues {
    /// Opens the app's sheet that signs a source in again. `nil` where the app offers none.
    @Entry var reconnectSource: ((Source) -> Void)?
}

public extension SourceBrowser {
    /// Public for the Mac, which opens a source's browser in a window of its own (`desktop-clients`, the wave 3
    /// sources tasks): the stores and the source's rows as the phone's pane passes them.
    init(
        source: Source, model: LibraryModel, onOpen: @escaping (Publication, URL) -> Void,
        searching: String = "", onRetry: @escaping () async -> Void = {}
    ) {
        self.init(
            source: source, model: model, pins: .app, credentials: CredentialStore(),
            kavitaProgress: KavitaProgressStore(), lists: model.serverLists,
            publications: model.publications.filter { $0.sourceID == source.id },
            onOpen: onOpen, searching: searching, onRetry: onRetry
        )
    }
}

extension Publication {
    /// A publication opened from a share's own browser, filed under that share, so that a
    /// reader that loses the share can say which source went. One already filed keeps its
    /// own source.
    func filed(under sourceID: UUID) -> Publication {
        var filed = self
        filed.sourceID = filed.sourceID ?? sourceID
        return filed
    }
}
