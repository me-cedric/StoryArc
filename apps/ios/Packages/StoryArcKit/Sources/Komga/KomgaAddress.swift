public import Foundation

public import Catalogue

/// Where a Komga server is and how to prove who you are.
///
/// Komga takes an API key in `X-API-Key`, or Basic authentication. With a `username` the
/// `secret` is a password, without one it is an API key. Android's `KomgaAddress` is the same
/// type.
public struct KomgaAddress: Sendable, Equatable, CustomStringConvertible, CustomDebugStringConvertible {
    /// The server's root, with no `/api` and no trailing slash.
    public let base: URL
    public let secret: String
    public let username: String?

    public init(base: URL, secret: String, username: String? = nil) {
        self.base = base
        self.secret = secret
        self.username = username
    }

    /// The one header that carries the credential, for the client and for the download queue.
    public var credentialHeader: (name: String, value: String) {
        guard let username, !username.isEmpty else { return ("X-API-Key", secret) }
        return ("Authorization", "Basic " + Data("\(username):\(secret)".utf8).base64EncodedString())
    }

    /// Whether the credential may not be sent: `http` to a host that is not on the local
    /// network. The same rule, and the same list of local hosts, as a WebDAV folder.
    public var refusesClearTextCredentials: Bool {
        WebDavAddress.parse(base.absoluteString, username: "user")?.refusesClearTextCredentials ?? true
    }

    /// The credential as a catalogue credential, which is what the download queue reads back
    /// from the secure store: a named header for an API key, Basic for a password. So a
    /// transfer that resumes after a restart still carries the credential. Android writes the
    /// same string.
    public var credential: OpdsCredential {
        username.map { .basic(user: $0, password: secret) } ?? .header(name: "X-API-Key", value: secret)
    }

    /// What the secure store holds for this address.
    public var stored: String { credential.stored }

    /// The address a source's base and its stored secret make. Nil for anything else.
    public static func from(base: URL, stored: String) -> KomgaAddress? {
        switch OpdsCredential(stored: stored) {
        case let .basic(user, password)?: KomgaAddress(base: base, secret: password, username: user)
        case let .header(name, value)? where name == "X-API-Key": KomgaAddress(base: base, secret: value)
        default: nil
        }
    }

    /// One of Komga's routes, relative to the base. The query values are encoded.
    public func endpoint(_ path: String, query: [(String, String)] = []) -> URL? {
        var text = base.absoluteString + "/api/" + path
        if !query.isEmpty {
            text += "?" + query.map { "\($0.0)=\(Self.encode($0.1))" }.joined(separator: "&")
        }
        return URL(string: text)
    }

    /// Where one book's file comes from. A path and an id, and no secret.
    public func fileURL(bookId: String) -> URL? {
        guard let id = try? Self.segment(bookId) else { return nil }
        return endpoint("v1/books/\(id)/file")
    }

    /// An id as one path segment: whatever it holds, it cannot climb out of its route.
    /// An id that is empty, `.` or `..` is refused, because `.` is not encoded.
    public static func segment(_ id: String) throws -> String {
        guard !id.isEmpty, id != ".", id != ".." else { throw KomgaError.badAddress }
        return encode(id)
    }

    private static func encode(_ text: String) -> String {
        text.addingPercentEncoding(withAllowedCharacters: unreserved) ?? ""
    }

    private static let unreserved = CharacterSet(
        charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    )

    /// The server, and whether a secret is held. Never the secret.
    public var description: String {
        "KomgaAddress(base: \(base.absoluteString), username: \(username ?? "none"), "
            + "secret: \(secret.isEmpty ? "none" : "redacted"))"
    }

    public var debugDescription: String { description }

    /// An address from what a reader typed. A missing scheme is completed to `https`. Nil for
    /// no host, a scheme other than `http` or `https`, a query, or an empty secret.
    public static func from(base typed: String, secret: String, username: String? = nil) -> KomgaAddress? {
        let key = secret.trimmingCharacters(in: .whitespacesAndNewlines)
        let text = typed.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !key.isEmpty, !text.isEmpty, text.rangeOfCharacter(from: .whitespacesAndNewlines) == nil
        else { return nil }
        // The secret travels in a header: a control character would split the request.
        let unsafe = [key, text, username ?? ""].contains {
            $0.unicodeScalars.contains { CharacterSet.controlCharacters.contains($0) }
        }
        guard !unsafe else { return nil }
        guard let components = URLComponents(string: text.contains("://") ? text : "https://\(text)"),
              let scheme = components.scheme?.lowercased(), scheme == "http" || scheme == "https",
              let host = components.host?.lowercased(), !host.isEmpty,
              components.query == nil, components.fragment == nil
        else { return nil }
        var path = components.percentEncodedPath
        while path.hasSuffix("/") { path.removeLast() }
        if path.hasSuffix("/api") { path.removeLast(4) }
        let port = components.port.map { ":\($0)" } ?? ""
        let shown = host.contains(":") ? "[\(host)]" : host
        guard let url = URL(string: "\(scheme)://\(shown)\(port)\(path)") else { return nil }
        let user = username?.trimmingCharacters(in: .whitespaces)
        return KomgaAddress(base: url, secret: key, username: user?.isEmpty == false ? user : nil)
    }

    public static func == (lhs: KomgaAddress, rhs: KomgaAddress) -> Bool {
        lhs.base == rhs.base && lhs.secret == rhs.secret && lhs.username == rhs.username
    }
}
