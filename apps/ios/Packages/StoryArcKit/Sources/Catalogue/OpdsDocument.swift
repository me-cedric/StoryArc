public import Foundation

/// Reads a response body as an OPDS feed, whichever of the two OPDS dialects it is.
///
/// `opds-catalog`: the app detects the version "from the response rather than requiring
/// the user to declare it". Nobody who has a catalogue URL knows whether their server
/// speaks Atom or JSON, and asking is a question with no good answer.
public enum OpdsDocument {
    /// Parses a body, using the declared content type as a hint and the bytes as the
    /// authority.
    ///
    /// The content type is only a hint on purpose. Servers that get it wrong are common:
    /// several return `text/xml` for an Atom feed and at least one returns
    /// `application/octet-stream` for both. The first non-whitespace byte is not wrong.
    public static func parse(
        _ data: Data,
        contentType: String? = nil,
        baseURL: URL
    ) throws -> OpdsFeed {
        guard let first = data.first(where: { !($0 == 0x20 || $0 == 0x09 || $0 == 0x0a || $0 == 0x0d) })
        else { throw OpdsError.empty }

        if first == UInt8(ascii: "{") {
            return try OpdsJson.parse(data, baseURL: baseURL)
        }
        if first == UInt8(ascii: "<") {
            // An HTML page is also angle-bracketed, and is what a misconfigured server or a
            // login wall returns. Named here rather than left to the Atom parser, which
            // would report a missing element and send the reader looking for the wrong
            // thing.
            if looksLikeHTML(data) { throw OpdsError.notAFeed(received: .html) }
            return try OpdsAtom.parse(data, baseURL: baseURL)
        }
        throw OpdsError.notAFeed(received: .unrecognised(contentType: contentType))
    }

    /// A typed address, completed to a URL the way a browser would.
    ///
    /// `https` is added when no scheme was typed, because that is what a reader means and
    /// because defaulting to `http` would send a password in the clear. A bare host with no
    /// path is left alone: the server decides where its root feed is.
    public static func address(from typed: String) -> URL? {
        let trimmed = typed.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        let completed = trimmed.contains("://") ? trimmed : "https://\(trimmed)"
        guard let url = URL(string: completed), let host = url.host(), !host.isEmpty,
              !host.contains(" ")
        else { return nil }
        return url
    }

    /// A possibly relative href, made absolute against the feed it came from.
    ///
    /// The scheme is judged here rather than where the address is fetched, because here is
    /// the only place that sees it once. An absolute `file:`, `ftp:` or `jar:` href replaces
    /// the base entirely, and every later step — the cover load, the download, the next
    /// page — would then be working from an address nothing had looked at. Nil, so a feed
    /// that names one has named nothing.
    static func resolve(_ href: String, relativeTo base: URL) -> URL? {
        guard let url = URL(string: href, relativeTo: base)?.absoluteURL,
              OpdsOrigin.isFetchable(url)
        else { return nil }
        return url
    }

    /// The same, for a search template, which is not a URL and must not become one.
    ///
    /// A template carries `{searchTerms}`, `URL` percent-encodes a brace on the way in, and
    /// a server handed `%7BsearchTerms%7D` searches for that literal string. So the braces
    /// are put back and the result stays a string — there is nothing to fetch until a term
    /// is substituted in.
    static func resolveTemplate(_ href: String, relativeTo base: URL) -> String? {
        resolve(href, relativeTo: base).map(template(of:))
    }

    /// An address resolved by ``resolve(_:relativeTo:)``, with its braces put back.
    static func template(of url: URL) -> String {
        url.absoluteString
            .replacingOccurrences(of: "%7B", with: "{")
            .replacingOccurrences(of: "%7D", with: "}")
    }

    /// Whether the body opens an HTML document rather than an XML one.
    ///
    /// Looks only at the head of the body: an Atom feed can legitimately *contain* the
    /// word `html`, in a summary or an XHTML content element, and scanning the whole
    /// document would call that page HTML.
    private static func looksLikeHTML(_ data: Data) -> Bool {
        let head = (String(bytes: data.prefix(512), encoding: .utf8) ?? "").lowercased()
        if head.contains("<!doctype html") || head.contains("<html") { return true }
        // An XML declaration followed by an XHTML root is still a page, not a feed.
        return head.contains("<?xml") && head.contains("xhtml")
    }
}

/// Why a URL did not yield a catalogue.
///
/// `opds-catalog`: when a URL "returns something that is not an OPDS feed", the app "says
/// what it received — an HTML page, a redirect, a 404 — instead of reporting a generic
/// failure". Each of those is a case here so the message can be written once and be true.
public enum OpdsError: Error, Equatable, Sendable {
    /// The response had no body.
    case empty

    /// The body parsed, but is not a catalogue.
    case notAFeed(received: Received)

    /// The body is the right dialect and is malformed.
    case malformed(reason: String)

    /// The server answered, unhappily.
    case http(status: Int)

    /// The server asked who is calling.
    case unauthorized(scheme: AuthenticationScheme?)

    /// The address is one this app will not follow.
    ///
    /// Not an HTTP outcome — nothing was sent. A feed named something that is not a web
    /// address, or named cleartext from a source the reader reaches over `https`.
    case refusedAddress

    /// A redirect this app could not use: a loop, or a 3xx with no `Location` to follow.
    ///
    /// 11.8: both used to surface as ``refusedAddress``, which told the reader the app
    /// had *declined* a redirect it understood — the sentence for a downgrade or a
    /// non-web target, said over a server fault neither of those is.
    case redirect

    /// What arrived instead of a feed.
    public enum Received: Equatable, Sendable {
        case html
        case unrecognised(contentType: String?)
    }

    /// Whether trying the same request again could plausibly succeed.
    ///
    /// A 503 or a 500 is a server having a moment; a 404 is a URL that will still be a 404
    /// in eight seconds, and a body that is not a feed will not become one. Retrying those
    /// spends a reader's data to arrive at the same answer.
    public var isTransient: Bool {
        switch self {
        case let .http(status): status >= 500 || status == 408 || status == 429
        case .empty: true
        case .notAFeed, .malformed, .unauthorized, .refusedAddress, .redirect: false
        }
    }

    /// How a 401 asked to be answered.
    ///
    /// `opds-catalog` requires support for "HTTP Basic and Bearer tokens", and the
    /// challenge is the only thing that says which one this server wants.
    public enum AuthenticationScheme: String, Equatable, Sendable {
        case basic
        case bearer

        /// Reads the scheme out of a `WWW-Authenticate` header.
        public init?(challenge: String) {
            let name = challenge
                .trimmingCharacters(in: .whitespaces)
                .prefix { !$0.isWhitespace }
                .lowercased()
            switch name {
            case "basic": self = .basic
            case "bearer": self = .bearer
            default: return nil
            }
        }
    }
}
