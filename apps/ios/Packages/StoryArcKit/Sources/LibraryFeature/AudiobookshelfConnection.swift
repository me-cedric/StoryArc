public import Foundation
public import Audiobookshelf
public import Catalogue
public import Persistence
public import StoryArcCore

/// Adding an Audiobookshelf server, from an address, a user and a password to a saved source.
///
/// `audiobookshelf-server`: the app signs in, shows the account, and saves the source only
/// after that. The password is not kept; the token the server hands back goes to the secure
/// store in the catalogue's bearer format, so the download queue can read it. Android's
/// `AudiobookshelfConnection` is the same flow.
@Observable
@MainActor
public final class AudiobookshelfConnection {
    public enum Step: Equatable, Sendable {
        case entering
        case connecting
        /// The server's certificate is not one the system vouches for.
        case untrusted(UntrustedCertificate)
        case confirmed(AudiobookshelfAccount)
        case failed(String)
    }

    public private(set) var step: Step = .entering

    public var address = ""
    public var username = ""
    public var password = ""

    public var canConnect: Bool {
        step != .connecting
            && !address.trimmingCharacters(in: .whitespaces).isEmpty
            && !username.trimmingCharacters(in: .whitespaces).isEmpty
            && !password.isEmpty
    }

    /// The source being re-authorised, when there is one: its identifier and place are kept.
    public private(set) var replacing: Source?

    private let credentials: CredentialStore?
    private let pins: CertificatePins
    private let pinStore: CertificatePinStore?

    public init(
        credentials: CredentialStore? = nil,
        pins: CertificatePins = AudiobookshelfClient.defaultPins,
        pinStore: CertificatePinStore? = nil
    ) {
        self.credentials = credentials
        self.pins = pins
        self.pinStore = pinStore
    }

    /// The address and the user come back. The password does not: it was just refused.
    public func prefill(from source: Source) {
        replacing = source
        address = source.locator ?? ""
        username = source.displayName.components(separatedBy: " \u{b7} ").first ?? ""
        password = ""
        step = .entering
    }

    public func connect() async {
        let typed = address.trimmingCharacters(in: .whitespaces)
        guard let url = URL(string: typed), AudiobookshelfAccount.accepts(url) else {
            step = .failed(Self.text("kavita.error.notAnAddress"))
            return
        }
        step = .connecting
        do {
            let account = try await AudiobookshelfClient(pins: pins)
                .login(address: url, user: username.trimmingCharacters(in: .whitespaces), password: password)
            step = .confirmed(account)
        } catch AbsError.untrusted(let certificate) {
            step = .untrusted(certificate)
        } catch AbsError.refused {
            step = .failed(Self.text("audiobookshelf.error.rejected"))
        } catch {
            step = .failed(Self.text("audiobookshelf.error.notAudiobookshelf"))
        }
    }

    /// Accepts one certificate, then tries again. Only reachable once the fingerprint is shown.
    public func trustCertificate() async {
        guard case let .untrusted(certificate) = step else { return }
        pins.pin(certificate.fingerprint, for: certificate.host)
        pinStore?.pin(certificate.fingerprint, for: certificate.host)
        await connect()
    }

    /// The source to save. Nil when the token cannot be stored, and the step says so.
    public func source() -> Source? {
        guard case let .confirmed(account) = step else { return nil }
        guard let source = AudiobookshelfSource.make(account: account, credentials: credentials, replacing: replacing)
        else {
            step = .failed(Self.text("audiobookshelf.error.secretNotStored"))
            return nil
        }
        // Nothing of the password outlives the sign-in.
        password = ""
        return source
    }

    public func reset() { step = .entering }

    /// Hands every ``AudiobookshelfClient`` the app's pin set. Called once, at launch.
    public static func shareAppPins() {
        AudiobookshelfClient.defaultPins = .app
    }

    private static func text(_ key: String.LocalizationValue) -> String {
        String(localized: key, bundle: .module.inChosenLanguage, locale: .storyArc)
    }
}

/// A confirmed Audiobookshelf account, written down as a source.
enum AudiobookshelfSource {
    /// Nil when the token cannot be stored: a source without it fails on the next launch with
    /// nothing to explain why.
    static func make(
        account: AudiobookshelfAccount, credentials: CredentialStore?, replacing: Source? = nil
    ) -> Source? {
        let id = replacing?.id ?? UUID()
        let reference = replacing?.credentialReference ?? CredentialStore.reference(for: id)
        let stored = AudiobookshelfSources.stored(account)
        guard let credentials, credentials.save(stored, for: reference) else { return nil }
        return Source(
            id: id,
            displayName: "\(account.user) \u{b7} \(account.address.host() ?? "Audiobookshelf")",
            kind: .audiobookshelfServer,
            state: .connected,
            lastSuccessfulSync: Date(),
            credentialReference: reference,
            locator: account.address.absoluteString
        )
    }
}

/// What is needed to open a saved Audiobookshelf source.
public struct AudiobookshelfSourcePage: Sendable, Identifiable {
    public let id: String
    public let title: String
    public let account: AudiobookshelfAccount

    /// Nil when the source is not an Audiobookshelf server, has no address, or has lost its token.
    public init?(source: Source, credentials: CredentialStore?) {
        guard let account = AudiobookshelfSources.account(for: source, credentials: credentials) else { return nil }
        id = source.id.uuidString
        title = source.displayName
        self.account = account
    }
}

extension AudiobookshelfSourcePage {
    /// Asks the server for the libraries. A refused token is the one state that asks the reader
    /// to act; anything else is grey.
    func reach(pins: CertificatePins) async -> SourceConnectionState {
        do {
            _ = try await AudiobookshelfClient(pins: pins).libraries(account)
            return .connected
        } catch AbsError.refused {
            return .unauthorized(reason: String(localized: "source.state.unauthorized",
                                                bundle: .module.inChosenLanguage, locale: .storyArc))
        } catch {
            return .unreachable(since: Date())
        }
    }
}
