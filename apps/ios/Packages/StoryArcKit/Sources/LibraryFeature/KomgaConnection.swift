public import Foundation
public import Catalogue
public import Komga
public import Persistence
public import StoryArcCore

/// Adding a Komga server, from an address and a secret to a saved source.
///
/// `komga-server`: the app asks the server who the secret belongs to, shows the account, and
/// saves the source only after that. The secret is an API key, or a password when a user name
/// is given. Android's `KomgaConnection` is the same flow.
@Observable
@MainActor
public final class KomgaConnection {
    public enum Step: Equatable, Sendable {
        case entering
        case connecting
        /// The server's certificate is not one the system vouches for.
        case untrusted(UntrustedCertificate)
        case confirmed(KomgaIdentity)
        case failed(String)
    }

    public private(set) var step: Step = .entering

    public var address = ""
    /// Empty for an API key.
    public var username = ""
    public var secret = ""

    public var canConnect: Bool {
        step != .connecting
            && !address.trimmingCharacters(in: .whitespaces).isEmpty
            && !secret.trimmingCharacters(in: .whitespaces).isEmpty
    }

    /// The source being re-authorised, when there is one: its identifier and place are kept.
    public private(set) var replacing: Source?

    private let credentials: CredentialStore?
    private let pins: CertificatePins
    private let pinStore: CertificatePinStore?
    private var resolved: KomgaAddress?

    public init(
        credentials: CredentialStore? = nil,
        pins: CertificatePins = KomgaClient.defaultPins,
        pinStore: CertificatePinStore? = nil
    ) {
        self.credentials = credentials
        self.pins = pins
        self.pinStore = pinStore
    }

    /// The address and the user name come back. The secret does not: it was just refused.
    public func prefill(from source: Source) {
        replacing = source
        address = source.locator ?? ""
        secret = ""
        let stored = source.credentialReference.flatMap { credentials?.secret(for: $0) }
        let base = source.locator.flatMap { URL(string: $0) }
        username = base.flatMap { base in stored.flatMap { KomgaAddress.from(base: base, stored: $0)?.username } } ?? ""
        step = .entering
    }

    public func connect() async {
        guard let address = KomgaAddress.from(base: self.address, secret: secret, username: username) else {
            step = .failed(Self.text("kavita.error.notAnAddress"))
            return
        }
        step = .connecting
        do {
            let identity = try await KomgaClient(address: address, pins: pins).connect()
            resolved = address
            step = .confirmed(identity)
        } catch KomgaError.untrusted(let certificate) {
            step = .untrusted(certificate)
        } catch let error as KomgaError {
            step = .failed(Self.describe(error))
        } catch {
            step = .failed(CatalogueMessages.reachability(error))
        }
    }

    /// Hands every ``KomgaClient`` the app's pin set. Called once, at launch.
    public static func shareAppPins() {
        KomgaClient.defaultPins = .app
    }

    /// Accepts one certificate, then tries again. Only reachable once the fingerprint is shown.
    public func trustCertificate() async {
        guard case let .untrusted(certificate) = step else { return }
        pins.pin(certificate.fingerprint, for: certificate.host)
        pinStore?.pin(certificate.fingerprint, for: certificate.host)
        await connect()
    }

    /// The source to save. Nil when the secret cannot be stored, and the step says so.
    public func source() -> Source? {
        guard case let .confirmed(identity) = step, let address = resolved else { return nil }
        guard let source = KomgaSource.make(
            address: address, identity: identity, credentials: credentials, replacing: replacing
        ) else {
            step = .failed(Self.text("komga.error.secretNotStored"))
            return nil
        }
        return source
    }

    public func reset() { step = .entering }

    static func describe(_ error: KomgaError) -> String {
        switch error {
        case .badAddress: text("kavita.error.notAnAddress")
        case .unexpectedResponse, .routeMissing: text("komga.error.notKomga")
        case .unauthorized: text("komga.error.rejected")
        case .clearTextCredentials: text("komga.error.clearText")
        case .untrusted: text("catalogue.untrusted.title")
        case .unreachable: text("source.state.unreachable")
        case let .http(status):
            String(format: text("catalogue.error.http"), status)
        }
    }

    private static func text(_ key: String.LocalizationValue) -> String {
        String(localized: key, bundle: .module.inChosenLanguage, locale: .storyArc)
    }
}

/// A confirmed Komga server, written down as a source.
enum KomgaSource {
    /// Nil when the secret cannot be stored: a Komga source without it fails on the next
    /// launch with nothing to explain why. The registry gets the base address only.
    static func make(
        address: KomgaAddress,
        identity: KomgaIdentity,
        credentials: CredentialStore?,
        replacing: Source? = nil
    ) -> Source? {
        let id = replacing?.id ?? UUID()
        let reference = replacing?.credentialReference ?? CredentialStore.reference(for: id)
        guard let credentials, credentials.save(address.stored, for: reference) else { return nil }
        return Source(
            id: id,
            displayName: "\(identity.username) · \(address.base.host() ?? "Komga")",
            kind: .komgaServer,
            state: .connected,
            lastSuccessfulSync: Date(),
            credentialReference: reference,
            locator: address.base.absoluteString
        )
    }
}

/// What is needed to open a saved Komga source.
public struct KomgaSourcePage: Sendable, Identifiable {
    public let id: String
    public let title: String
    public let address: KomgaAddress

    public init(id: String, title: String, address: KomgaAddress) {
        self.id = id
        self.title = title
        self.address = address
    }

    /// Nil when the source is not a Komga server, has no address, or has lost its secret, which
    /// is what `unauthorized` means and needs the reader to fix.
    public init?(source: Source, credentials: CredentialStore?) {
        guard source.kind == .komgaServer,
              let locator = source.locator,
              let base = URL(string: locator),
              let reference = source.credentialReference,
              let stored = credentials?.secret(for: reference),
              let address = KomgaAddress.from(base: base, stored: stored)
        else { return nil }
        id = source.id.uuidString
        title = source.displayName
        self.address = address
    }
}

extension KomgaSourcePage {
    /// Asks the server who the secret belongs to. A refused secret is the one state that asks the
    /// reader to act; anything else is grey.
    func reach(pins: CertificatePins) async -> SourceConnectionState {
        do {
            _ = try await KomgaClient(address: address, pins: pins).connect()
            return .connected
        } catch KomgaError.unauthorized {
            return .unauthorized(reason: String(localized: "source.state.unauthorized",
                                                bundle: .module.inChosenLanguage, locale: .storyArc))
        } catch {
            return .unreachable(since: Date())
        }
    }
}
