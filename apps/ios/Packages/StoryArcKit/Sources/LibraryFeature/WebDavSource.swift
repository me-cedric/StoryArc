import Catalogue
import Foundation
import Persistence
import Smb
import StoryArcCore

/// What is needed to open a saved WebDAV folder: the same source kind as a share, told apart by
/// its locator (`http(s)://` here, `smb://` for ``SmbPage``). Android's `WebDavPage` is its twin.
struct WebDavPage: Sendable {
    let id: String
    let title: String
    let address: WebDavAddress

    /// Nil when the source is not a WebDAV folder, has no address, or has lost its password.
    init?(source: Source, credentials: CredentialStore?) {
        self.init(source: source) { credentials?.secret(for: $0) }
    }

    /// The same, with the secure store replaced by `secret`, which a host test can supply.
    init?(source: Source, secret: (String) -> String?) {
        guard source.kind == .networkShare, let locator = source.locator,
              WebDavAddress.isWebDavLocator(locator)
        else { return nil }
        // Stored as `OpdsCredential` is, so that `SourceRangeTransport` and the download queue,
        // which read every source's secret that way, send this folder's credential too.
        let stored = source.credentialReference.flatMap(secret)
        var basic: (user: String, password: String)?
        if let stored, case let .basic(user, password)? = OpdsCredential(stored: stored) {
            basic = (user, password)
        }
        if source.credentialReference != nil, basic == nil { return nil }
        guard var address = WebDavAddress.fromLocator(locator, password: basic?.password) else { return nil }
        if let basic {
            address = WebDavAddress(url: address.url, username: basic.user, password: basic.password) ?? address
        }
        id = source.id.uuidString
        title = source.displayName
        self.address = address
    }

    /// The bounded walk of ``SmbContributor``, over this folder.
    func walk(
        source: UUID,
        pins: CertificatePins,
        queue: [String]? = nil,
        configuration: URLSessionConfiguration? = nil
    ) async throws -> SmbContributor.Page {
        let client = WebDavClient(address: address, pins: pins, configuration: configuration)
        let address = address
        return try await SmbContributor.page(
            source: source,
            queue: queue ?? [address.rootPath],
            list: { folder in
                try await client.list(folder).map {
                    SmbEntry(name: $0.name, path: $0.path, isDirectory: $0.isDirectory, length: $0.length)
                }
            },
            locate: { address.url(for: $0.path) }
        )
    }
}

/// What a WebDAV refusal means for the source that named it. Only a refused password needs the
/// reader; a server that does not answer is offline, which is grey.
enum WebDavSourceState {
    static func of(_ error: any Error, at moment: Date, unauthorizedReason: String) -> SourceConnectionState {
        if case WebDavError.unauthorized = error { return .unauthorized(reason: unauthorizedReason) }
        return .unreachable(since: moment)
    }
}

extension WebDavPage {
    /// One listing of the folder says whether the source answers.
    func reach(pins: CertificatePins) async -> SourceConnectionState {
        do {
            _ = try await WebDavClient(address: address, pins: pins).list()
            return .connected
        } catch {
            return WebDavSourceState.of(
                error,
                at: Date(),
                unauthorizedReason: String(localized: "source.state.unauthorized",
                                           bundle: .module.inChosenLanguage, locale: .storyArc)
            )
        }
    }
}
