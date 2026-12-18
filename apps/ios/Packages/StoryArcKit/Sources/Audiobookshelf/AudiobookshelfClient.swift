public import Foundation

public import Catalogue
public import Persistence

/// A configured Audiobookshelf server. The token is the login's bearer token; the password is
/// used once and never kept. Android's `AudiobookshelfAccount` is the same value.
public struct AudiobookshelfAccount: Sendable, Equatable, CustomStringConvertible, CustomDebugStringConvertible {
    public let address: URL
    public let user: String
    public let token: String

    public init(address: URL, user: String, token: String) {
        self.address = address
        self.user = user
        self.token = token
    }

    /// The server and the user, never the token.
    public var description: String { "AudiobookshelfAccount(address: \(address), user: \(user), token: redacted)" }

    public var debugDescription: String { description }

    /// Whether a server may be at the address: `http` or `https`, and `http` only to a host on
    /// the local network, as for WebDAV. The token goes in a header and must not cross the open web.
    public static func accepts(_ address: URL) -> Bool {
        guard let scheme = address.scheme?.lowercased(), ["http", "https"].contains(scheme),
              let checked = WebDavAddress(url: address.absoluteString, username: "user")
        else { return false }
        return !checked.refusesClearTextCredentials
    }
}

/// The requests of the Audiobookshelf API. Pure: a test reads them, and the client sends them.
public enum AbsRequest {
    static let jsonLimit = 4 * 1024 * 1024
    static let coverLimit = 8 * 1024 * 1024

    public static func login(address: URL, user: String, password: String) -> URLRequest {
        var request = URLRequest(url: address.appending(path: "login"))
        request.httpMethod = "POST"
        request.timeoutInterval = 15
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try? JSONSerialization.data(withJSONObject: ["username": user, "password": password])
        return request
    }

    public static func libraries(_ account: AudiobookshelfAccount) -> URLRequest {
        authed("GET", "api/libraries", account)
    }

    public static func items(
        _ account: AudiobookshelfAccount, library: String, page: Int, size: Int
    ) throws -> URLRequest {
        let query = "limit=\(size)&page=\(page)&sort=media.metadata.title"
        return try authed("GET", "api/libraries/\(enc(library))/items?\(query)", account)
    }

    public static func item(_ account: AudiobookshelfAccount, id: String) throws -> URLRequest {
        try authed("GET", "api/items/\(enc(id))?expanded=1", account)
    }

    public static func cover(_ account: AudiobookshelfAccount, id: String) throws -> URLRequest {
        try authed("GET", "api/items/\(enc(id))/cover?width=400", account)
    }

    /// The request for one audio file. The download path sends it; the token stays in the header.
    public static func file(_ account: AudiobookshelfAccount, id: String, ino: String) throws -> URLRequest {
        try authed("GET", "api/items/\(enc(id))/file/\(enc(ino))/download", account)
    }

    public static func progress(_ account: AudiobookshelfAccount, id: String) throws -> URLRequest {
        try authed("GET", "api/me/progress/\(enc(id))", account)
    }

    /// Sends one local position. The route that takes a list is used on both platforms, because
    /// Android's `HttpURLConnection` refuses `PATCH`. The server keeps the record with the newer
    /// `lastUpdate`. shortcut: the API docs mark this route deprecated; move to `PATCH` when it goes.
    public static func push(
        _ account: AudiobookshelfAccount, id: String, currentTime: Double, duration: Double, finished: Bool,
        now: Date = Date()
    ) -> URLRequest {
        var request = authed("POST", "api/me/sync-local-progress", account)
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let entry: [String: Any] = [
            "id": "local_\(id)", "libraryItemId": id, "currentTime": currentTime, "duration": duration,
            "progress": duration > 0 ? min(1, max(0, currentTime / duration)) : 0,
            "isFinished": finished, "lastUpdate": Int64(now.timeIntervalSince1970 * 1000),
        ]
        request.httpBody = try? JSONSerialization.data(withJSONObject: ["localMediaProgress": [entry]])
        return request
    }

    /// `.` is not encoded, so an id of `.` or `..` would become a path segment of its own.
    private static func enc(_ part: String) throws -> String {
        guard !part.isEmpty, part != ".", part != ".." else { throw AbsError.badId }
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-._~"))
        return part.addingPercentEncoding(withAllowedCharacters: allowed) ?? part
    }

    private static func authed(_ method: String, _ path: String, _ account: AudiobookshelfAccount) -> URLRequest {
        // Built from a string: `appending(path:)` would escape the `?` of a query.
        let base = account.address.absoluteString.hasSuffix("/")
            ? String(account.address.absoluteString.dropLast()) : account.address.absoluteString
        var request = URLRequest(url: URL(string: "\(base)/\(path)") ?? account.address)
        request.httpMethod = method
        request.timeoutInterval = 15
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("Bearer \(account.token)", forHTTPHeaderField: "Authorization")
        return request
    }
}

public enum AbsError: Error, Equatable {
    /// The server did not answer, or answered something that is not Audiobookshelf.
    case unreachable
    /// The server refused the user, the password or the token (401, 403).
    case refused
    /// The server has no such item or record (404).
    case notFound
    /// An id that is empty, `.` or `..` is never sent.
    case badId
    /// The server's certificate is not one the system trusts and the reader has not pinned.
    case untrusted(UntrustedCertificate)
}

/// Talks to the server the reader typed, and to no other.
public final class AudiobookshelfClient: Sendable {
    /// Every certificate a reader accepted before this launch.
    nonisolated(unsafe) public static var defaultPins = CertificatePins(CertificatePinStore().pins())

    private let session: URLSession
    private let trust: OpdsTrustDelegate

    public init(
        configuration: URLSessionConfiguration? = nil, pins: CertificatePins = AudiobookshelfClient.defaultPins
    ) {
        trust = OpdsTrustDelegate(pins: pins)
        // The trust rule is installed whatever configuration a caller passes, so a test session has it too.
        session = URLSession(configuration: configuration ?? .ephemeral, delegate: trust, delegateQueue: nil)
    }

    /// A `URLSession` holds its delegate until it is invalidated, and the client going away does not do it.
    deinit { session.finishTasksAndInvalidate() }

    /// The account for a user and password, or ``AbsError/refused``. The password is not kept.
    public func login(address: URL, user: String, password: String) async throws -> AudiobookshelfAccount {
        let request = AbsRequest.login(address: address, user: user, password: password)
        let login: AbsLogin = try decode(try await send(request, at: address))
        guard let token = login.user.token, !token.isEmpty else { throw AbsError.refused }
        return AudiobookshelfAccount(address: address, user: user, token: token)
    }

    public func libraries(_ account: AudiobookshelfAccount) async throws -> [AbsLibrary] {
        let answer: AbsLibraries = try decode(try await send(AbsRequest.libraries(account), at: account.address))
        return (answer.libraries ?? []).filter(\.isBooks)
    }

    public func items(
        _ account: AudiobookshelfAccount, library: String, page: Int = 0, size: Int = 50
    ) async throws -> AbsPage {
        let request = try AbsRequest.items(account, library: library, page: page, size: size)
        return try decode(try await send(request, at: account.address))
    }

    public func item(_ account: AudiobookshelfAccount, id: String) async throws -> AbsItem {
        try decode(try await send(AbsRequest.item(account, id: id), at: account.address))
    }

    public func cover(_ account: AudiobookshelfAccount, id: String) async throws -> Data {
        try await send(AbsRequest.cover(account, id: id), at: account.address, limit: AbsRequest.coverLimit)
    }

    /// The server's record for a book, or nil when it has none.
    public func progress(_ account: AudiobookshelfAccount, id: String) async throws -> AbsProgress? {
        do {
            return try decode(try await send(AbsRequest.progress(account, id: id), at: account.address))
        } catch AbsError.notFound { return nil }
    }

    public func push(
        _ account: AudiobookshelfAccount, id: String, currentTime: Double, duration: Double, finished: Bool
    ) async throws {
        let request = AbsRequest.push(
            account, id: id, currentTime: currentTime, duration: duration, finished: finished)
        _ = try await send(request, at: account.address)
    }

    private func decode<T: Decodable>(_ data: Data) throws -> T {
        do { return try JSONDecoder().decode(T.self, from: data) } catch { throw AbsError.unreachable }
    }

    // The rule is read on the server address: a request URL has a query, which `WebDavAddress` refuses.
    private func send(_ request: URLRequest, at address: URL, limit: Int = AbsRequest.jsonLimit) async throws -> Data {
        guard AudiobookshelfAccount.accepts(address) else { throw AbsError.unreachable }
        let bytes: URLSession.AsyncBytes
        let response: URLResponse
        do { (bytes, response) = try await session.bytes(for: request, delegate: NoRedirect(trust: trust)) } catch {
            // The certificate is the story, and the `URLError` is not.
            if let refused = trust.takeRefusal() { throw AbsError.untrusted(refused) }
            throw AbsError.unreachable
        }
        guard let http = response as? HTTPURLResponse else { throw AbsError.unreachable }
        if http.statusCode == 401 || http.statusCode == 403 { throw AbsError.refused }
        if http.statusCode == 404 { throw AbsError.notFound }
        guard (200...299).contains(http.statusCode) else { throw AbsError.unreachable }
        var data = Data()
        do {
            for try await byte in bytes {
                guard data.count < limit else { throw AbsError.unreachable }
                data.append(byte)
            }
        } catch { throw AbsError.unreachable }
        return data
    }
}

/// Follows no redirect: one would carry the token to another origin, and `URLSession` then
/// answers with the redirect itself, which is an unreachable server. A per-task delegate takes the
/// authentication challenge before the session's, so it forwards the challenge to the trust rule.
private final class NoRedirect: NSObject, URLSessionTaskDelegate, Sendable {
    let trust: OpdsTrustDelegate

    init(trust: OpdsTrustDelegate) { self.trust = trust }

    func urlSession(
        _ session: URLSession, task: URLSessionTask, didReceive challenge: URLAuthenticationChallenge
    ) async -> (URLSession.AuthChallengeDisposition, URLCredential?) {
        await trust.urlSession(session, didReceive: challenge)
    }

    func urlSession(
        _ session: URLSession, task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest
    ) async -> URLRequest? { nil }
}

/// Where the account lives: address and user on `UserDefaults`, the token in the Keychain,
/// never in the defaults.
public struct AudiobookshelfAccountStore: @unchecked Sendable {
    let defaults: UserDefaults
    private let credentials: CredentialStore
    private static let reference = "abs.token"

    public init(defaults: UserDefaults = .standard, credentials: CredentialStore = CredentialStore()) {
        self.defaults = defaults
        self.credentials = credentials
    }

    public func load() -> AudiobookshelfAccount? {
        guard let text = defaults.string(forKey: "abs.address"), let address = URL(string: text),
              let user = defaults.string(forKey: "abs.user"), !user.isEmpty,
              let token = credentials.secret(for: Self.reference)
        else { return nil }
        return AudiobookshelfAccount(address: address, user: user, token: token)
    }

    @discardableResult
    public func save(_ account: AudiobookshelfAccount) -> Bool {
        guard credentials.save(account.token, for: Self.reference) else { return false }
        defaults.set(account.address.absoluteString, forKey: "abs.address")
        defaults.set(account.user, forKey: "abs.user")
        return true
    }

    public func clear() {
        credentials.remove(Self.reference)
        for name in ["address", "user"] { defaults.removeObject(forKey: "abs.\(name)") }
    }
}
