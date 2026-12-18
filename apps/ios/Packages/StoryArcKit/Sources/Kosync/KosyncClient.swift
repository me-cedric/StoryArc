public import Foundation

public import Catalogue
internal import CryptoKit
public import Persistence

/// A configured kosync server. The key is KOReader's: the MD5 of the password, in hex.
public struct KosyncAccount: Sendable, Equatable {
    public let address: URL
    public let user: String
    public let key: String
    /// Names this install to the server, so KOReader can show which device wrote a position.
    public let deviceID: String

    public init(address: URL, user: String, key: String, deviceID: String) {
        self.address = address
        self.user = user
        self.key = key
        self.deviceID = deviceID
    }

    /// Whether the address may hold this account: `http` or `https`, and `http` only to a host on
    /// the local network, as for WebDAV. The key goes in a header and must not cross the open web.
    public static func accepts(_ address: URL) -> Bool {
        guard let scheme = address.scheme?.lowercased(), ["http", "https"].contains(scheme),
              let checked = WebDavAddress(url: address.absoluteString, username: "user")
        else { return false }
        return !checked.refusesClearTextCredentials
    }

    public static func key(forPassword password: String) -> String {
        Insecure.MD5.hash(data: Data(password.utf8)).map { String(format: "%02x", $0) }.joined()
    }
}

/// The requests of the kosync API. Pure: a test reads them, and the client sends them.
public enum KosyncRequest {

    public static func authorize(_ account: KosyncAccount) -> URLRequest {
        request("users/auth", "GET", account)
    }

    public static func progress(of document: String, _ account: KosyncAccount) -> URLRequest {
        var pull = request("syncs/progress/\(document)", "GET", account)
        // A pull holds the opening of a book, so a server that stalls is given four seconds.
        pull.timeoutInterval = 4
        return pull
    }

    public static func push(
        document: String, progress: String, percentage: Double, _ account: KosyncAccount, device: String
    ) -> URLRequest {
        var request = request("syncs/progress", "PUT", account)
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let body: [String: Any] = [
            "document": document, "progress": progress, "percentage": percentage,
            "device": device, "device_id": account.deviceID,
        ]
        request.httpBody = try? JSONSerialization.data(withJSONObject: body)
        return request
    }

    private static func request(_ path: String, _ method: String, _ account: KosyncAccount) -> URLRequest {
        var request = URLRequest(url: account.address.appending(path: path))
        request.httpMethod = method
        request.timeoutInterval = 15
        request.setValue("application/vnd.koreader.v1+json", forHTTPHeaderField: "Accept")
        request.setValue(account.user, forHTTPHeaderField: "x-auth-user")
        request.setValue(account.key, forHTTPHeaderField: "x-auth-key")
        return request
    }
}

public enum KosyncError: Error, Equatable {
    /// The server did not answer, or answered something that is not kosync.
    case unreachable
    /// The server refused the user or the key (401).
    case refused
    /// The server's certificate is not one the system trusts and the reader has not pinned.
    case untrusted(UntrustedCertificate)
}

/// Talks to the server the reader configured, and to no other.
public final class KosyncClient: Sendable {
    /// Every certificate a reader accepted before this launch. `Kosync` sits below
    /// `LibraryFeature`, which holds the app's shared set, so it loads the store itself; a pin
    /// accepted in Settings is added here at once.
    nonisolated(unsafe) public static var defaultPins = CertificatePins(CertificatePinStore().pins())

    private let account: KosyncAccount
    private let session: URLSession
    private let trust: OpdsTrustDelegate

    public init(
        account: KosyncAccount,
        configuration: URLSessionConfiguration? = nil,
        pins: CertificatePins = KosyncClient.defaultPins
    ) {
        self.account = account
        trust = OpdsTrustDelegate(pins: pins)
        // The trust rule is installed whatever configuration a caller passes, so a test
        // session has it too.
        session = URLSession(configuration: configuration ?? .ephemeral, delegate: trust, delegateQueue: nil)
    }

    /// A `URLSession` holds its delegate until it is invalidated, and the client going away does not do it.
    deinit { session.finishTasksAndInvalidate() }

    /// Whether the server accepts this user and key.
    public func authorize() async throws {
        _ = try await send(KosyncRequest.authorize(account))
    }

    /// The server's record for a book, or nil when it has none.
    public func progress(of document: String) async throws -> KosyncRemote? {
        KosyncRemote.parse(try await send(KosyncRequest.progress(of: document, account)))
    }

    public func push(document: String, progress: String, percentage: Double, device: String = "StoryArc") async throws {
        _ = try await send(KosyncRequest.push(
            document: document, progress: progress, percentage: percentage, account, device: device))
    }

    private func send(_ request: URLRequest) async throws -> Data {
        guard KosyncAccount.accepts(account.address) else { throw KosyncError.unreachable }
        let bytes: URLSession.AsyncBytes
        let response: URLResponse
        do { (bytes, response) = try await session.bytes(for: request, delegate: NoRedirect()) } catch {
            // The certificate is the story, and the `URLError` is not.
            if let refused = trust.takeRefusal() { throw KosyncError.untrusted(refused) }
            throw KosyncError.unreachable
        }
        guard let http = response as? HTTPURLResponse else { throw KosyncError.unreachable }
        if http.statusCode == 401 { throw KosyncError.refused }
        // A book the server has never seen can answer 404 on some servers; that is no record.
        if http.statusCode == 404 { return Data("{}".utf8) }
        guard (200...299).contains(http.statusCode) else { throw KosyncError.unreachable }
        var data = Data()
        do {
            for try await byte in bytes {
                guard data.count < Self.maxBodyBytes else { throw KosyncError.unreachable }
                data.append(byte)
            }
        } catch { throw KosyncError.unreachable }
        return data
    }

    private static let maxBodyBytes = 1024 * 1024
}

/// Follows no redirect: one would carry the key headers to another origin, and `URLSession`
/// then answers with the redirect itself, which is an unreachable server.
private final class NoRedirect: NSObject, URLSessionTaskDelegate, Sendable {
    func urlSession(
        _ session: URLSession, task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest
    ) async -> URLRequest? { nil }
}

/// Where the account lives: address, user and device on `UserDefaults`, the key in the
/// Keychain, never in the defaults.
public struct KosyncAccountStore: @unchecked Sendable {
    let defaults: UserDefaults
    private let credentials: CredentialStore
    private static let reference = "kosync.key"

    public init(defaults: UserDefaults = .standard, credentials: CredentialStore = CredentialStore()) {
        self.defaults = defaults
        self.credentials = credentials
    }

    public func load() -> KosyncAccount? {
        guard let text = defaults.string(forKey: "kosync.address"), let address = URL(string: text),
              let user = defaults.string(forKey: "kosync.user"), !user.isEmpty,
              let key = credentials.secret(for: Self.reference)
        else { return nil }
        return KosyncAccount(
            address: address, user: user, key: key,
            deviceID: defaults.string(forKey: "kosync.device") ?? ""
        )
    }

    @discardableResult
    public func save(_ account: KosyncAccount) -> Bool {
        guard credentials.save(account.key, for: Self.reference) else { return false }
        defaults.set(account.address.absoluteString, forKey: "kosync.address")
        defaults.set(account.user, forKey: "kosync.user")
        defaults.set(account.deviceID, forKey: "kosync.device")
        return true
    }

    public func clear() {
        credentials.remove(Self.reference)
        for name in ["address", "user", "device"] { defaults.removeObject(forKey: "kosync.\(name)") }
    }
}
