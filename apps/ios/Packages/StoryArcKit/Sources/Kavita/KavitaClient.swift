public import Foundation

public import Catalogue

/// A Kavita server, and what StoryArc asks it.
///
/// Kavita already speaks OPDS, and a reader can add one as a catalogue today. This exists
/// because, as the spec puts it, "OPDS cannot express collections, reading lists, per-page
/// progress, or the 'want to read' state" — the difference between browsing a Kavita server
/// and being a Kavita client.
///
/// **Built against Kavita's documented API and a mock of it, not against a live server.**
/// Nobody here has one. The shapes below are what the documentation describes; the first
/// person to point this at a real Kavita should expect to correct something, and the mock in
/// `scripts/kavita-server.mjs` is where a correction gets recorded.
public actor KavitaClient {
    public let address: KavitaAddress

    private let session: URLSession

    /// The session token, held only in memory.
    ///
    /// `kavita-server` requires the app to "manage session tokens without exposing them to
    /// the user". Not persisted either: a token is short-lived, the API key that mints one
    /// is what the secure store holds, and a stale token on disk is one more thing that can
    /// be wrong on a cold launch.
    private var token: String?

    /// What the server said about itself, once it has been asked.
    public private(set) var identity: KavitaIdentity?

    // shortcut: a process-wide default, not a parameter on each of the call sites; make it
    // a parameter when a second pin set can exist.
    /// The certificates a reader has pinned, applied by the same rule as an OPDS catalogue.
    ///
    /// Set once at launch to the app's one pin set. `Kavita` cannot see that set, which lives
    /// above `Persistence`, so the app hands it in. Empty until then, so a client built in a
    /// test pins nothing.
    nonisolated(unsafe) public static var defaultPins = CertificatePins()

    private let trust: OpdsTrustDelegate

    public init(
        address: KavitaAddress,
        configuration: URLSessionConfiguration? = nil,
        pins: CertificatePins = KavitaClient.defaultPins
    ) {
        self.address = address
        trust = OpdsTrustDelegate(pins: pins)
        let configured = configuration ?? {
            let configuration = URLSessionConfiguration.ephemeral
            // Nothing cached to disk, for the reason the catalogue client gives: a response
            // can name a reader's whole library.
            configuration.urlCache = nil
            configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
            configuration.timeoutIntervalForRequest = 20
            return configuration
        }()
        // Installed whatever configuration a caller passes, so a test session has it too.
        session = URLSession(configuration: configured, delegate: trust, delegateQueue: nil)
    }

    /// One GET against an endpoint, as bytes.
    public func get(_ path: String, query: [URLQueryItem] = []) async throws -> Data {
        guard let url = address.endpoint(path, query: query) else { throw KavitaError.badAddress }
        return try await send(URLRequest(url: url))
    }

    /// The routes this server has answered 404 to, so the discovery is paid for once.
    ///
    /// Held here because this actor is one server. It lives for the session and no longer:
    /// the answer is cheap to find again, and the registry of saved sources is a place for
    /// what a reader chose rather than for what a server happened to answer.
    private var unsupported: Set<String> = []

    /// Sends a request to a route an older Kavita may not have, and remembers a 404.
    ///
    /// **A client cannot ask a Kavita what version it is.** Measured on 2026-09-06:
    /// `/api/Server/version`, `/api/Health/api-version` and `/api/Server/accepting-connections`
    /// all answer 404, `/api/Server/server-info-slim` is admin-only, and swagger is off in
    /// production. So feature detection is the only detection there is, and the feature is
    /// the route answering at all.
    ///
    /// **Only a 404 counts.** A 401, a 403, a 500 or a timeout is the key or the server being
    /// wrong for a moment, and reading one of those as "old server" would turn one expired
    /// token into a permanent downgrade that no later good answer could undo. A 404 from the
    /// token route is not counted either: `authenticate` names that route before it travels.
    ///
    /// **There is no older shape to fall back to.** No documented v1 of these routes was
    /// found, and Kavita's controllers carry no `[Obsolete]` marker naming one. Inventing a
    /// request shape would be a guess a reader pays for, so this refuses in a sentence the
    /// screens can draw instead.
    func sendVersioned(_ request: URLRequest, path: String) async throws -> Data {
        guard !unsupported.contains(path) else { throw KavitaError.routeMissing(path: path) }
        do {
            return try await send(request)
        } catch KavitaError.http(status: 404) {
            unsupported.insert(path)
            throw KavitaError.routeMissing(path: path)
        }
    }

    /// Lets the session's own queue go when the client does.
    ///
    /// A `URLSession` holds its delegate and an operation queue until it is invalidated,
    /// and neither is released by the client being deallocated. The catalogue client learnt
    /// this the same way: a test run that passed every assertion and then crashed on the
    /// way out.
    deinit {
        session.finishTasksAndInvalidate()
    }

    /// Authenticates, and stops.
    ///
    /// One request, because the server answers only one question a plugin may ask: who is
    /// this key. This used to ask a second, `Server/server-info`, to gate the server on a
    /// minimum version. That route is in no shipped Kavita -- absent from the published
    /// `openapi.json` of v0.8.6, v0.8.8, v0.8.9.1, v0.9.0 and v0.9.1.4, and 404 on a live
    /// 0.9.1.4 -- so the 404 threw and **adding a Kavita source failed for every reader on
    /// every version**. The gate it fed could never fire for the same reason.
    ///
    /// The gate was deleted rather than repaired on 2026-09-07, because nothing can feed
    /// it and nothing would use it. No route states the version: `Server/version`,
    /// `Health/api-version` and `Server/accepting-connections` all 404,
    /// `Server/server-info-slim` is admin only, swagger is off in production, and
    /// `Health` answers `Ok` with no version in it. And the verbs of every route either
    /// client calls are identical across those five releases, which is April 2025 to
    /// September 2026, so a version number would decide nothing.
    ///
    /// What replaces it is feature detection, which was already here:
    /// ``sendVersioned(_:path:)`` reads a 404 on a listing route as that route missing,
    /// remembers it for the session, and says so in a sentence.
    @discardableResult
    public func connect() async throws -> KavitaIdentity {
        let identity = KavitaIdentity(username: try await authenticate())
        self.identity = identity
        return identity
    }

    /// The session token, for a request this client is not making itself.
    ///
    /// `offline-downloads` 1.9 sends a kept chapter through the app's one download queue, so
    /// that it streams to disk and the reader gets the row, the pause and the retry every
    /// other download has. That queue builds its own request and therefore needs the header
    /// value, and the secure store it would otherwise ask holds the *API key*, which this
    /// route does not accept. So the token is minted here, once, and handed over.
    ///
    /// Still never written down, which is what `kavita-server` asks: the caller holds it for
    /// the one transfer and the queue drops it when that transfer lands.
    public func authorization() async throws -> String {
        if token == nil { _ = try await authenticate() }
        guard let token else { throw KavitaError.keyRejected }
        return token
    }

    /// Exchanges the API key for a session token.
    private func authenticate() async throws -> String {
        guard let url = address.endpoint(
            "Plugin/authenticate",
            query: [
                URLQueryItem(name: "apiKey", value: address.apiKey),
                URLQueryItem(name: "pluginName", value: "StoryArc"),
            ]
        ) else { throw KavitaError.badAddress }

        var request = URLRequest(url: url)
        request.httpMethod = "POST"

        // A 404 here is this route missing, not whichever route the caller wanted. Letting it
        // travel outwards lets `sendVersioned` record it against a listing the reader never
        // reached, and that listing then refuses for the rest of the session.
        let data: Data
        do {
            data = try await send(request, authenticated: false)
        } catch KavitaError.http(status: 404) {
            throw KavitaError.routeMissing(path: "Plugin/authenticate")
        }
        guard let account = try? JSONDecoder().decode(KavitaAccount.self, from: data) else {
            throw KavitaError.unexpectedResponse
        }
        token = account.token
        return account.username
    }

    /// One round trip. A certificate refusal is the story, and the `URLError` is not.
    private func roundTrip(_ request: URLRequest) async throws -> (Data, URLResponse) {
        do {
            return try await session.data(for: request)
        } catch {
            if let refused = trust.takeRefusal() { throw KavitaError.untrusted(refused) }
            throw error
        }
    }

    /// One chapter, streamed to `destination` and never held in memory, and its media type.
    ///
    /// ``chapter(_:)`` keeps the whole body in a `Data`, which for a large issue is the
    /// archive twice over. The system writes the body to a temporary file as it arrives and
    /// this moves that file into place, so `destination` is either absent or whole. Signs in,
    /// and signs in once more on a 401, the way ``send(_:authenticated:onType:)`` does.
    public func chapterToFile(
        _ id: Int,
        to destination: URL,
        onProgress: (@Sendable (_ received: Int64, _ total: Int64) -> Void)? = nil
    ) async throws -> String? {
        guard let url = address.endpoint(
            "Download/chapter",
            query: [URLQueryItem(name: "chapterId", value: String(id))]
        ) else { throw KavitaError.badAddress }

        for attempt in 0..<2 {
            if token == nil { _ = try await authenticate() }
            var request = URLRequest(url: url)
            request.setValue("Bearer \(token ?? "")", forHTTPHeaderField: "Authorization")
            let (temporary, response) = try await download(request, onProgress: onProgress)
            defer { try? FileManager.default.removeItem(at: temporary) }
            guard let http = response as? HTTPURLResponse else { throw KavitaError.unexpectedResponse }
            if http.statusCode == 401 {
                token = nil
                if attempt == 0 { continue }
                throw KavitaError.keyRejected
            }
            guard (200...299).contains(http.statusCode) else {
                throw KavitaError.http(status: http.statusCode)
            }
            try? FileManager.default.removeItem(at: destination)
            try FileManager.default.moveItem(at: temporary, to: destination)
            return http.value(forHTTPHeaderField: "Content-Type")?
                .components(separatedBy: ";").first?
                .trimmingCharacters(in: .whitespaces)
        }
        throw KavitaError.keyRejected
    }

    private func download(
        _ request: URLRequest,
        onProgress: (@Sendable (Int64, Int64) -> Void)? = nil
    ) async throws -> (URL, URLResponse) {
        do {
            guard let onProgress else { return try await session.download(for: request) }
            return try await observedDownload(request, onProgress)
        } catch {
            if let refused = trust.takeRefusal() { throw KavitaError.untrusted(refused) }
            throw error
        }
    }

    /// A download that says how many bytes have arrived. The `async` download has no progress hook
    /// that fires, so this runs the task itself and watches its byte count. The system deletes the
    /// temporary file when the completion handler returns, so the handler moves it first.
    private func observedDownload(
        _ request: URLRequest,
        _ onProgress: @escaping @Sendable (Int64, Int64) -> Void
    ) async throws -> (URL, URLResponse) {
        let watch = DownloadWatch()
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { continuation in
                let task = session.downloadTask(with: request) { temporary, response, error in
                    if let error { continuation.resume(throwing: error); return }
                    guard let temporary, let response else {
                        continuation.resume(throwing: KavitaError.unexpectedResponse)
                        return
                    }
                    let kept = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
                    do {
                        try FileManager.default.moveItem(at: temporary, to: kept)
                        continuation.resume(returning: (kept, response))
                    } catch {
                        continuation.resume(throwing: error)
                    }
                }
                watch.start(task, onProgress)
            }
        } onCancel: {
            watch.cancel()
        }
    }

    /// One request, re-authenticating once if the token has expired.
    ///
    /// `kavita-server`: when a token expires "the app re-authenticates with the stored API
    /// key and retries the request once, without the user seeing an error". Once, not in a
    /// loop: a server that answers 401 to a freshly minted token is saying the key is gone,
    /// and retrying forever would hide that.
    func send(
        _ request: URLRequest,
        authenticated: Bool = true,
        onType: ((String?) -> Void)? = nil
    ) async throws -> Data {
        var attempt = request
        if authenticated {
            if token == nil { _ = try await authenticate() }
            attempt.setValue("Bearer \(token ?? "")", forHTTPHeaderField: "Authorization")
        }
        attempt.setValue("application/json", forHTTPHeaderField: "Accept")

        let (data, response) = try await roundTrip(attempt)
        guard let http = response as? HTTPURLResponse else { throw KavitaError.unexpectedResponse }

        if http.statusCode == 401, authenticated {
            token = nil
            _ = try await authenticate()
            var retry = request
            retry.setValue("Bearer \(token ?? "")", forHTTPHeaderField: "Authorization")
            retry.setValue("application/json", forHTTPHeaderField: "Accept")
            let (retried, retriedResponse) = try await roundTrip(retry)
            guard let http = retriedResponse as? HTTPURLResponse else {
                throw KavitaError.unexpectedResponse
            }
            // Still refused after a fresh token: the key itself is no longer valid.
            guard http.statusCode != 401 else { throw KavitaError.keyRejected }
            guard (200...299).contains(http.statusCode) else {
                throw KavitaError.http(status: http.statusCode)
            }
            onType?(http.value(forHTTPHeaderField: "Content-Type")?
                .components(separatedBy: ";").first?
                .trimmingCharacters(in: .whitespaces))
            return retried
        }

        if http.statusCode == 401 { throw KavitaError.keyRejected }
        guard (200...299).contains(http.statusCode) else {
            throw KavitaError.http(status: http.statusCode)
        }
        onType?(http.value(forHTTPHeaderField: "Content-Type")?
            .components(separatedBy: ";").first?
            .trimmingCharacters(in: .whitespaces))
        return data
    }
}

/// Who the reader is on this server, which is all authentication answers with.
///
/// It held a version until 2026-09-07. Nothing could fill that field: no route on any
/// shipped Kavita states the server's version to a plugin. See ``KavitaClient/connect()``.
public struct KavitaIdentity: Sendable, Equatable {
    public let username: String

    public init(username: String) {
        self.username = username
    }
}

/// Why a Kavita server did not answer the way it should.
public enum KavitaError: Error, Equatable, Sendable {
    case badAddress
    case unexpectedResponse

    /// The API key is no longer valid. `kavita-server`: the source is marked `unauthorized`
    /// "with an explanation and an action to enter a new key".
    case keyRejected

    /// The server does not have this route, so it is an older Kavita than this app can use.
    ///
    /// The only signal there is. Nothing states a version: see ``KavitaClient/connect()``
    /// and ``KavitaClient/sendVersioned(_:path:)``.
    case routeMissing(path: String)

    /// The picture is larger than ``KavitaClient/coverUploadCeiling``, so it is not sent.
    ///
    /// Refused here rather than by the server: a rejected body is a wasted upload on a
    /// connection a reader may be paying for, and the server's answer to one is a 413 that
    /// says nothing about which limit was passed.
    case imageTooLarge

    /// The picture holds no bytes, so there is nothing to write.
    case imageRejected

    /// The server's certificate is not one the system trusts and the reader has not pinned.
    case untrusted(UntrustedCertificate)

    case http(status: Int)
}

/// What `Plugin/authenticate` returns.
struct KavitaAccount: Decodable {
    let username: String
    let token: String
}
