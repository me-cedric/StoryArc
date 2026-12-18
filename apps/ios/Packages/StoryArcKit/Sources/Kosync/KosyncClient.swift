public import Foundation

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
        request("syncs/progress/\(document)", "GET", account)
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
}

/// Talks to the server the reader configured, and to no other.
public struct KosyncClient: Sendable {
    private let account: KosyncAccount
    private let session: URLSession

    public init(account: KosyncAccount, session: URLSession = URLSession(configuration: .ephemeral)) {
        self.account = account
        self.session = session
    }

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
        let data: Data
        let response: URLResponse
        do { (data, response) = try await session.data(for: request) } catch { throw KosyncError.unreachable }
        guard let http = response as? HTTPURLResponse else { throw KosyncError.unreachable }
        if http.statusCode == 401 { throw KosyncError.refused }
        // A book the server has never seen can answer 404 on some servers; that is no record.
        if http.statusCode == 404 { return Data("{}".utf8) }
        guard (200...299).contains(http.statusCode) else { throw KosyncError.unreachable }
        return data
    }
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
