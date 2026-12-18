public import Foundation

/// Why a folder could not be listed. Each case is a sentence the add sheet can say.
public enum WebDavError: Error, Equatable, Sendable {
    /// Nothing answered. A normal state, drawn grey.
    case unreachable
    /// 401 or 403. The one case a reader has to act on.
    case unauthorized
    /// 404.
    case notFound
    /// The server answered, but not with a `207 Multi-Status`.
    case notWebDav(status: Int)
    /// Basic credentials were about to travel in clear text to a host off the local network.
    case clearTextCredentials
    /// A document type, too many entries, or too large an answer.
    case hostile
    /// The certificate is not trusted. Carries it, so the reader can be asked to pin it.
    case untrusted(UntrustedCertificate)
}

/// Lists WebDAV folders: one `PROPFIND` with `Depth: 1` each.
///
/// A file is not read here. Streaming and downloading go through `SourceRangeTransport` and
/// `OpdsClient`, which already send this source's credential and apply its certificate pins.
/// An actor for the reason `OpdsClient` is one: the trust delegate's refusal is read right
/// after the request that caused it. Android's `WebDavClient` is its twin.
public actor WebDavClient {
    private let session: URLSession
    private let trust: OpdsTrustDelegate
    nonisolated public let address: WebDavAddress
    nonisolated public let pins: CertificatePins

    public init(
        address: WebDavAddress,
        pins: CertificatePins = CertificatePins(),
        configuration: URLSessionConfiguration? = nil
    ) {
        self.address = address
        self.pins = pins
        let delegate = OpdsTrustDelegate(pins: pins)
        let configured = configuration ?? {
            let configuration = URLSessionConfiguration.ephemeral
            configuration.urlCache = nil
            configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
            configuration.timeoutIntervalForRequest = 20
            return configuration
        }()
        trust = delegate
        session = URLSession(configuration: configured, delegate: delegate, delegateQueue: nil)
    }

    deinit {
        session.finishTasksAndInvalidate()
    }

    /// The certificate refused since this was last asked, for the pin prompt.
    public func lastRefusedCertificate() -> UntrustedCertificate? {
        trust.takeRefusal()
    }

    /// Lists the folder at the server `path`, or the address's own folder.
    public func list(_ path: String? = nil) async throws -> [WebDavEntry] {
        if address.refusesClearTextCredentials { throw WebDavError.clearTextCredentials }
        var target = path ?? address.rootPath
        for _ in 0...Self.maxRedirects {
            let (body, response) = try await request(target)
            switch response.statusCode {
            case 207:
                return try WebDavListing.parse(body, folder: target, origin: address.origin)
            case 301, 302, 307, 308:
                guard let location = response.value(forHTTPHeaderField: "Location"),
                      let base = address.url(for: target),
                      let moved = URL(string: location, relativeTo: base)?.absoluteURL,
                      OpdsOrigin(url: moved) == address.origin
                else { throw WebDavError.notWebDav(status: response.statusCode) }
                target = moved.path(percentEncoded: false)
            case 401, 403: throw WebDavError.unauthorized
            case 404: throw WebDavError.notFound
            default: throw WebDavError.notWebDav(status: response.statusCode)
            }
        }
        throw WebDavError.notWebDav(status: 310)
    }

    private func request(_ path: String) async throws -> (Data, HTTPURLResponse) {
        guard let url = address.url(for: path) else { throw WebDavError.unreachable }
        var request = URLRequest(url: url)
        request.httpMethod = "PROPFIND"
        request.httpBody = Self.body
        request.setValue("1", forHTTPHeaderField: "Depth")
        request.setValue("application/xml", forHTTPHeaderField: "Content-Type")
        request.setValue("application/xml", forHTTPHeaderField: "Accept")
        if let credential = address.credential {
            request.setValue(credential.header, forHTTPHeaderField: "Authorization")
        }

        let bytes: URLSession.AsyncBytes
        let response: URLResponse
        do {
            (bytes, response) = try await session.bytes(for: request, delegate: RefuseRedirects())
        } catch {
            if let refused = trust.takeRefusal() { throw WebDavError.untrusted(refused) }
            throw WebDavError.unreachable
        }
        guard let http = response as? HTTPURLResponse else { throw WebDavError.unreachable }
        if http.expectedContentLength > Self.maxBodyBytes { throw WebDavError.hostile }

        var body = Data()
        do {
            for try await byte in bytes {
                body.append(byte)
                if body.count > Self.maxBodyBytes { throw WebDavError.hostile }
            }
        } catch let error as WebDavError {
            throw error
        } catch {
            throw WebDavError.unreachable
        }
        return (body, http)
    }

    /// A redirect is read by the client, which keeps the method and checks the origin.
    private final class RefuseRedirects: NSObject, URLSessionTaskDelegate, Sendable {
        func urlSession(
            _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
            newRequest request: URLRequest
        ) async -> URLRequest? { nil }
    }

    private static let maxRedirects = 3
    private static let maxBodyBytes = 4 * 1024 * 1024
    private static let body = Data(
        ("<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop>"
            + "<d:resourcetype/><d:getcontentlength/></d:prop></d:propfind>").utf8
    )
}
