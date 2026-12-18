public import Catalogue
public import Foundation
public import Persistence
public import StoryArcCore

/// Adding a WebDAV folder, from an address to a saved source.
///
/// `network-share`'s *WebDAV transport*: the folder is listed before it is saved, and the
/// specific failure is said. The same state machine as ``CatalogueConnection``, over one
/// `PROPFIND`. Android's `WebDavConnection` is its twin.
@Observable
@MainActor
public final class WebDavConnection {
    public enum Step: Equatable, Sendable {
        case entering
        case connecting
        /// The server's certificate is not one the system vouches for.
        case untrusted(UntrustedCertificate)
        /// The folder listed. `name` is what the source will be called.
        case confirmed(name: String)
        case failed(String)
    }

    public private(set) var step: Step = .entering

    public var address = ""
    public var user = ""
    public var password = ""

    /// The source being put back when a refused password is re-entered. See
    /// ``CatalogueConnection/replacing``.
    public private(set) var replacing: Source?

    private let pins: CertificatePins
    private let pinStore: CertificatePinStore?
    private let credentials: CredentialStore?
    private let configuration: URLSessionConfiguration?
    private var resolved: WebDavAddress?

    public init(
        pins: CertificatePins = CertificatePins(),
        pinStore: CertificatePinStore? = nil,
        credentials: CredentialStore? = nil,
        configuration: URLSessionConfiguration? = nil
    ) {
        self.pins = pins
        self.pinStore = pinStore
        self.credentials = credentials
        self.configuration = configuration
    }

    public var canConnect: Bool {
        !address.trimmingCharacters(in: .whitespaces).isEmpty && step != .connecting
    }

    /// The address and the user name come back, the password does not.
    public func prefill(from source: Source) {
        replacing = source
        let parsed = source.locator.flatMap { WebDavAddress.fromLocator($0, password: nil) }
        address = parsed?.url ?? ""
        user = parsed?.username ?? ""
        password = ""
        step = .entering
    }

    public func connect() async {
        guard let target = WebDavAddress.parse(
            address,
            username: user.isEmpty ? nil : user,
            password: password.isEmpty ? nil : password
        ) else {
            step = .failed(String(localized: "webdav.error.notAnAddress",
                                  bundle: .module.inChosenLanguage, locale: .storyArc))
            return
        }
        await attempt(target)
    }

    /// Accepts the one certificate the sheet showed, then tries again. Only reachable from
    /// ``Step/untrusted(_:)``.
    public func trustCertificate() async {
        guard case let .untrusted(certificate) = step, let target = resolved else { return }
        pins.pin(certificate.fingerprint, for: certificate.host)
        pinStore?.pin(certificate.fingerprint, for: certificate.host)
        await attempt(target)
    }

    /// The source to save. Nil before the folder listed, or when the password cannot be
    /// stored, and the step says so.
    public func source() -> Source? {
        guard case let .confirmed(name) = step, let target = resolved else { return nil }
        let id = replacing?.id ?? UUID()
        var reference: String?
        if let credential = target.credential {
            let key = replacing?.credentialReference ?? CredentialStore.reference(for: id)
            // The form every source's secret is stored in, which the ranged reader and the
            // download queue read back by origin.
            guard credentials?.save(credential.stored, for: key) == true else {
                step = .failed(String(localized: "webdav.error.secretNotStored",
                                      bundle: .module.inChosenLanguage, locale: .storyArc))
                return nil
            }
            reference = key
        }
        return Source(
            id: id,
            displayName: name,
            kind: .networkShare,
            state: .connected,
            credentialReference: reference,
            locator: target.locator
        )
    }

    private func attempt(_ target: WebDavAddress) async {
        resolved = target
        step = .connecting
        do {
            _ = try await WebDavClient(address: target, pins: pins, configuration: configuration).list()
            step = .confirmed(name: target.displayName)
        } catch let error as WebDavError {
            if case let .untrusted(certificate) = error {
                step = .untrusted(certificate)
            } else {
                step = .failed(Self.describe(error))
            }
        } catch {
            step = .failed(Self.describe(.unreachable))
        }
    }

    /// The sentence for a refusal. The folder browser says the same ones.
    static func describe(_ error: WebDavError) -> String {
        let key: String.LocalizationValue = switch error {
        case .unreachable, .untrusted: "webdav.error.hostUnreachable"
        case .unauthorized: "webdav.error.authentication"
        case .notFound: "webdav.error.notFound"
        case .notWebDav: "webdav.error.notWebDav"
        case .clearTextCredentials: "webdav.error.clearText"
        case .hostile: "webdav.error.hostile"
        }
        return String(localized: key, bundle: .module.inChosenLanguage, locale: .storyArc)
    }
}
