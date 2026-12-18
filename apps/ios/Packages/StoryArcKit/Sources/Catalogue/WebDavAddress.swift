public import Foundation

/// A WebDAV folder as a reader typed it: an address, and maybe a user name and password.
///
/// `network-share`'s *WebDAV transport*. The address is the folder the library is rooted at.
/// The user name travels in ``locator`` as for an SMB share; the password never does, because
/// the registry holds one string per source and `sources` forbids a secret in it. Android's
/// `WebDavAddress` is the same type.
public struct WebDavAddress: Sendable, Equatable {
    /// Scheme, authority and path, with no user info and no trailing slash.
    public let url: String
    public let username: String?
    public let password: String?
    public let origin: OpdsOrigin

    /// Nil for an address with no host, another scheme, or a query or fragment, which a folder
    /// does not have.
    public init?(url: String, username: String? = nil, password: String? = nil) {
        guard let parts = URLComponents(string: url), let address = URL(string: url),
              let origin = OpdsOrigin(url: address),
              parts.query == nil, parts.fragment == nil
        else { return nil }
        self.url = url
        self.username = username
        self.password = password
        self.origin = origin
    }

    public var isGuest: Bool { username?.isEmpty != false }

    /// The path of the folder, percent-decoded, and `/` for the root.
    public var rootPath: String {
        let path = URLComponents(string: url)?.path ?? ""
        let trimmed = path.hasSuffix("/") ? String(path.dropLast()) : path
        return trimmed.isEmpty ? "/" : trimmed
    }

    public var displayName: String {
        let path = rootPath == "/" ? "" : rootPath
        return origin.host + path
    }

    public var credential: OpdsCredential? {
        isGuest ? nil : .basic(user: username ?? "", password: password ?? "")
    }

    /// Whether the credentials may not be sent.
    ///
    /// Basic puts the password on the wire in clear text on every request, so it goes over
    /// `https`, or over `http` to a host on the local network. That is the set App Transport
    /// Security already allows for `http` (`NSAllowsLocalNetworking`); Android permits all clear
    /// text, so the rule is applied in code on both platforms. A guest address is never refused.
    public var refusesClearTextCredentials: Bool {
        !isGuest && origin.scheme == "http" && !Self.isLocalHost(origin.host)
    }

    /// The address of a file or folder at a server `path`, the way the server will be asked.
    public func url(for path: String) -> URL? {
        let encoded = path.split(separator: "/", omittingEmptySubsequences: true)
            .map { $0.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? String($0) }
            .joined(separator: "/")
        // A trailing slash is kept: a server that redirects `/dav` to `/dav/` is asking for it.
        let slash = path.hasSuffix("/") && !encoded.isEmpty ? "/" : ""
        return URL(string: "\(origin.scheme)://\(authority)/\(encoded)\(slash)")
    }

    /// `host` or `host:port`, as a `Host` header and an address write it.
    public var authority: String {
        let standard = origin.scheme == "https" ? 443 : 80
        let host = origin.host.contains(":") ? "[\(origin.host)]" : origin.host
        return origin.port == standard ? host : "\(host):\(origin.port)"
    }

    /// What the source registry stores: the address with the user name and without the password.
    public var locator: String {
        let user = (username?.isEmpty == false)
            ? (username?.addingPercentEncoding(withAllowedCharacters: .urlUserAllowed) ?? "") + "@"
            : ""
        let path = URLComponents(string: url)?.percentEncodedPath ?? ""
        let trimmed = path.hasSuffix("/") ? String(path.dropLast()) : path
        return "\(origin.scheme)://\(user)\(authority)\(trimmed)"
    }

    /// Whether a stored locator is a WebDAV folder rather than an `smb://` share.
    public static func isWebDavLocator(_ locator: String) -> Bool {
        let lower = locator.lowercased()
        return lower.hasPrefix("http://") || lower.hasPrefix("https://")
    }

    /// Reads what a reader typed. A missing scheme is completed to `https`, never `http`, so
    /// reaching a server in clear text takes a reader typing `http://`.
    public static func parse(_ typed: String, username: String? = nil, password: String? = nil) -> WebDavAddress? {
        let trimmed = typed.trimmingCharacters(in: .whitespaces)
        guard !trimmed.isEmpty, trimmed.rangeOfCharacter(from: .whitespacesAndNewlines) == nil else { return nil }
        let full = trimmed.contains("://") ? trimmed : "https://\(trimmed)"
        guard let parts = URLComponents(string: full), let scheme = parts.scheme?.lowercased(),
              scheme == "http" || scheme == "https",
              let host = parts.host?.lowercased(), !host.isEmpty,
              parts.query == nil, parts.fragment == nil
        else { return nil }
        let port = parts.port.map { ":\($0)" } ?? ""
        let shown = host.contains(":") ? "[\(host)]" : host
        let encoded = parts.percentEncodedPath
        let path = encoded.hasSuffix("/") ? String(encoded.dropLast()) : encoded
        // A user name written into the address is the same as one typed in the field.
        let user = (username?.isEmpty == false) ? username : parts.user.flatMap { $0.isEmpty ? nil : $0 }
        return WebDavAddress(url: "\(scheme)://\(shown)\(port)\(path)", username: user, password: password)
    }

    /// Reads a stored ``locator`` back, with the password from the secure store.
    public static func fromLocator(_ locator: String, password: String?) -> WebDavAddress? {
        isWebDavLocator(locator) ? parse(locator, password: password) : nil
    }

    /// `localhost`, `.local` names, names with no dot, and private or link-local IP literals.
    static func isLocalHost(_ host: String) -> Bool {
        let name = host.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: "[]"))
        if name == "localhost" || name.hasSuffix(".local") || name == "::1" { return true }
        let uniqueLocal = name.hasPrefix("fc") || name.hasPrefix("fd")
        if name.hasPrefix("fe80:") || (name.contains(":") && uniqueLocal) { return true }
        let parts = name.split(separator: ".", omittingEmptySubsequences: false)
        let octets = parts.compactMap { Int($0) }
        if parts.count == 4, octets.count == 4, octets.allSatisfy({ (0...255).contains($0) }) {
            let (first, second) = (octets[0], octets[1])
            return first == 10 || first == 127 || (first == 172 && (16...31).contains(second))
                || (first == 192 && second == 168) || (first == 169 && second == 254)
        }
        return !name.contains(".") && !name.contains(":")
    }
}
