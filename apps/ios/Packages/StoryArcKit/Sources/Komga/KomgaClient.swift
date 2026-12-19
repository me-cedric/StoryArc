public import Foundation

public import Catalogue

/// A Komga server, and what StoryArc asks it.
///
/// **Built against Komga's published OpenAPI document and the mock in
/// `scripts/komga-server.mjs`, not against a live server.** Android's `KomgaClient` makes the
/// same requests.
///
/// An API key creates no session on Komga, so there is no token to mint or renew: the
/// credential header goes on every request, and a 401 or 403 means the secret is wrong. The
/// certificate pin is installed on the session, so it decides the handshake before a request is
/// written. A redirect is not followed, so the credential header cannot reach another origin,
/// and every answer is bounded.
public actor KomgaClient {
    public let address: KomgaAddress

    private let session: URLSession
    private let trust: OpdsTrustDelegate

    /// How many entries one list request asks for.
    public static let pageSize = 50

    /// The largest answer the client reads, in bytes. A book file is not read here.
    static let maxBodyBytes = 32 * 1024 * 1024

    // shortcut: a process-wide default, not a parameter on each call site; make it a
    // parameter when a second pin set can exist.
    nonisolated(unsafe) public static var defaultPins = CertificatePins()

    public init(
        address: KomgaAddress,
        configuration: URLSessionConfiguration? = nil,
        pins: CertificatePins = KomgaClient.defaultPins
    ) {
        self.address = address
        trust = OpdsTrustDelegate(pins: pins)
        let configured = configuration ?? {
            let configuration = URLSessionConfiguration.ephemeral
            // Nothing cached to disk: a response can name a reader's whole library.
            configuration.urlCache = nil
            configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
            configuration.timeoutIntervalForRequest = 20
            return configuration
        }()
        session = URLSession(configuration: configured, delegate: trust, delegateQueue: nil)
    }

    deinit {
        session.finishTasksAndInvalidate()
    }

    /// Asks who the secret belongs to, and nothing else.
    public func connect() async throws -> KomgaIdentity {
        KomgaIdentity(username: try decode(KomgaUser.self, try await get("v2/users/me")).email)
    }

    public func libraries() async throws -> [KomgaLibrary] {
        try decode([KomgaLibrary].self, try await get("v1/libraries"))
    }

    public func series(libraryId: String? = nil, page: Int = 0) async throws -> KomgaPage<KomgaSeries> {
        let filter = libraryId.map { [("library_id", $0)] } ?? []
        return try decode(
            KomgaPage<KomgaSeries>.self,
            try await get("v1/series", filter + paging(page, sort: "metadata.titleSort"))
        )
    }

    public func seriesDetail(id: String) async throws -> KomgaSeries {
        try decode(KomgaSeries.self, try await get("v1/series/\(KomgaAddress.segment(id))"))
    }

    public func book(id: String) async throws -> KomgaBook {
        try decode(KomgaBook.self, try await get("v1/books/\(KomgaAddress.segment(id))"))
    }

    public func books(seriesId: String, page: Int = 0) async throws -> KomgaPage<KomgaBook> {
        try decode(
            KomgaPage<KomgaBook>.self,
            try await get(
                "v1/series/\(KomgaAddress.segment(seriesId))/books",
                paging(page, sort: "metadata.numberSort")
            )
        )
    }

    public func readLists(page: Int = 0) async throws -> KomgaPage<KomgaReadList> {
        try decode(KomgaPage<KomgaReadList>.self, try await get("v1/readlists", paging(page)))
    }

    public func readListBooks(id: String, page: Int = 0) async throws -> KomgaPage<KomgaBook> {
        try decode(
            KomgaPage<KomgaBook>.self,
            try await get("v1/readlists/\(KomgaAddress.segment(id))/books", paging(page))
        )
    }

    public func collections(page: Int = 0) async throws -> KomgaPage<KomgaCollection> {
        try decode(KomgaPage<KomgaCollection>.self, try await get("v1/collections", paging(page)))
    }

    public func collectionSeries(id: String, page: Int = 0) async throws -> KomgaPage<KomgaSeries> {
        try decode(
            KomgaPage<KomgaSeries>.self,
            try await get("v1/collections/\(KomgaAddress.segment(id))/series", paging(page))
        )
    }

    /// Covers, as image bytes. The credential travels in the header, never in the address.
    public func seriesCover(id: String) async throws -> Data {
        try await get("v1/series/\(KomgaAddress.segment(id))/thumbnail")
    }

    public func bookCover(id: String) async throws -> Data {
        try await get("v1/books/\(KomgaAddress.segment(id))/thumbnail")
    }

    public func readListCover(id: String) async throws -> Data {
        try await get("v1/readlists/\(KomgaAddress.segment(id))/thumbnail")
    }

    public func collectionCover(id: String) async throws -> Data {
        try await get("v1/collections/\(KomgaAddress.segment(id))/thumbnail")
    }

    /// Writes the reader's place. `page` counts from 1, as Komga does. A book at its last page
    /// is sent with `completed`, which is what marks it read.
    public func setProgress(bookId: String, page: Int, completed: Bool) async throws {
        try await patchProgress(bookId, ["page": page, "completed": completed])
    }

    /// Marks a book read, without moving the page.
    public func markRead(bookId: String) async throws {
        try await patchProgress(bookId, ["completed": true])
    }

    /// Marks a book unread and drops its page.
    public func markUnread(bookId: String) async throws {
        _ = try await send("DELETE", "v1/books/\(KomgaAddress.segment(bookId))/read-progress", [], nil)
    }

    /// The header the download queue puts on a book request. The file is not read here: a book
    /// can be hundreds of megabytes and goes to disk through the app's one queue.
    nonisolated public func authorization() -> (name: String, value: String) { address.credentialHeader }

    private func patchProgress(_ bookId: String, _ fields: [String: Any]) async throws {
        guard let body = try? JSONSerialization.data(withJSONObject: fields, options: [.sortedKeys])
        else { throw KomgaError.badAddress }
        _ = try await send("PATCH", "v1/books/\(KomgaAddress.segment(bookId))/read-progress", [], body)
    }

    private func paging(_ page: Int, sort: String? = nil) -> [(String, String)] {
        [("page", String(page)), ("size", String(Self.pageSize))] + (sort.map { [("sort", $0)] } ?? [])
    }

    private func get(_ path: String, _ query: [(String, String)] = []) async throws -> Data {
        try await send("GET", path, query, nil)
    }

    private func send(
        _ method: String, _ path: String, _ query: [(String, String)], _ body: Data?
    ) async throws -> Data {
        if address.refusesClearTextCredentials { throw KomgaError.clearTextCredentials }
        guard let url = address.endpoint(path, query: query) else { throw KomgaError.badAddress }
        var request = URLRequest(url: url)
        request.httpMethod = method
        let credential = address.credentialHeader
        request.setValue(credential.value, forHTTPHeaderField: credential.name)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let body {
            request.httpBody = body
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }

        let bytes: URLSession.AsyncBytes
        let response: URLResponse
        do {
            (bytes, response) = try await session.bytes(for: request, delegate: TaskDelegate(trust: trust))
        } catch {
            if let refused = trust.takeRefusal() { throw KomgaError.untrusted(refused) }
            throw KomgaError.unreachable
        }
        guard let http = response as? HTTPURLResponse else { throw KomgaError.unexpectedResponse }
        try Self.check(http.statusCode, path)
        if http.expectedContentLength > Self.maxBodyBytes { throw KomgaError.unexpectedResponse }
        return try await Self.read(bytes)
    }

    private static func check(_ status: Int, _ path: String) throws {
        switch status {
        case 200...299: return
        case 401, 403: throw KomgaError.unauthorized
        case 404: throw KomgaError.routeMissing(path: path)
        default: throw KomgaError.http(status: status)
        }
    }

    /// The body, up to the cap. A body past it is refused, not truncated.
    private static func read(_ bytes: URLSession.AsyncBytes) async throws -> Data {
        var data = Data()
        do {
            for try await byte in bytes {
                data.append(byte)
                if data.count > maxBodyBytes { throw KomgaError.unexpectedResponse }
            }
        } catch let error as KomgaError {
            throw error
        } catch {
            throw KomgaError.unreachable
        }
        return data
    }

    private func decode<T: Decodable>(_ type: T.Type, _ data: Data) throws -> T {
        guard let value = try? JSONDecoder().decode(type, from: data) else { throw KomgaError.unexpectedResponse }
        return value
    }

    /// The per-task delegate. A redirect is the answer, not something to follow, so a credential
    /// header stays here. A per-task delegate also takes the certificate challenge before the
    /// session's, so it hands the challenge to the pin rule.
    private final class TaskDelegate: NSObject, URLSessionTaskDelegate, Sendable {
        let trust: OpdsTrustDelegate

        init(trust: OpdsTrustDelegate) { self.trust = trust }

        func urlSession(
            _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
            newRequest request: URLRequest
        ) async -> URLRequest? { nil }

        func urlSession(
            _ session: URLSession, task: URLSessionTask, didReceive challenge: URLAuthenticationChallenge
        ) async -> (URLSession.AuthChallengeDisposition, URLCredential?) {
            await trust.urlSession(session, didReceive: challenge)
        }
    }
}

/// Who the reader is on this server.
public struct KomgaIdentity: Sendable, Equatable {
    public let username: String

    public init(username: String) {
        self.username = username
    }
}

/// Why a Komga server did not answer the way it should.
public enum KomgaError: Error, Equatable, Sendable {
    case badAddress
    case unexpectedResponse
    /// Nothing answered. A normal state: the source is grey.
    case unreachable
    /// 401 or 403. The one state that asks the reader to enter a new secret.
    case unauthorized
    /// The credential was about to travel in clear text to a host off the local network.
    case clearTextCredentials
    /// 404. This server has no such route or no such thing.
    case routeMissing(path: String)
    case untrusted(UntrustedCertificate)
    /// A redirect, a server error, or any other status.
    case http(status: Int)
}
