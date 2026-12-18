import Foundation
import Testing

@testable import Komga

/// The address rules and the client, against a stubbed transport. Android's `KomgaTest`
/// asserts the same cases.
struct KomgaAddressTests {
    @Test("A typed base is tidied, and an unusable one is refused")
    func tidies() throws {
        for typed in ["https://k.example", "https://k.example/", "https://k.example/api", "k.example"] {
            #expect(KomgaAddress.from(base: typed, secret: "key")?.base.absoluteString == "https://k.example")
        }
        #expect(
            KomgaAddress.from(base: "http://nas.local:25600/komga/", secret: "key")?.base.absoluteString
                == "http://nas.local:25600/komga"
        )
        #expect(KomgaAddress.from(base: "ftp://k.example", secret: "key") == nil)
        #expect(KomgaAddress.from(base: "file:///etc/passwd", secret: "key") == nil)
        #expect(KomgaAddress.from(base: "https://k.example", secret: "  ") == nil)
        #expect(KomgaAddress.from(base: "https://k.example", secret: "ke\ny") == nil)
        #expect(KomgaAddress.from(base: "https://k.example", secret: "key", username: "an\rn") == nil)
        #expect(KomgaAddress.from(base: "https://k.example\u{1}", secret: "key") == nil)
        #expect(KomgaAddress.from(base: "https://k.example/?x=1", secret: "key") == nil)
        #expect(KomgaAddress.from(base: "https://k. example", secret: "key") == nil)
    }

    @Test("The credential is an API key or Basic")
    func credential() throws {
        let key = try #require(KomgaAddress.from(base: "https://k.example", secret: "key"))
        #expect(key.credentialHeader.name == "X-API-Key" && key.credentialHeader.value == "key")
        let basic = try #require(KomgaAddress.from(base: "https://k.example", secret: "pw", username: "ann"))
        #expect(basic.credentialHeader.name == "Authorization")
        // "ann:pw" in Base64.
        #expect(basic.credentialHeader.value == "Basic YW5uOnB3")
    }

    @Test("The stored secret round-trips for a key and for a password")
    func stored() throws {
        let base = try #require(URL(string: "https://k.example"))
        for address in [
            KomgaAddress(base: base, secret: "key"), KomgaAddress(base: base, secret: "p:w d", username: "ann"),
        ] {
            #expect(KomgaAddress.from(base: base, stored: address.stored) == address)
        }
        #expect(KomgaAddress.from(base: base, stored: "") == nil)
    }

    @Test("Clear text to a public host is refused and the local network is not")
    func clearText() throws {
        func refused(_ base: String) throws -> Bool {
            try #require(KomgaAddress.from(base: base, secret: "key")).refusesClearTextCredentials
        }
        #expect(try refused("http://komga.example.com"))
        #expect(try refused("http://8.8.8.8:25600"))
        #expect(try !refused("https://komga.example.com"))
        #expect(try !refused("http://192.168.1.5:25600"))
        #expect(try !refused("http://nas.local"))
        #expect(try !refused("http://localhost:25600"))
    }

    @Test("An address never says what the secret is")
    func redacts() throws {
        let address = try #require(
            KomgaAddress.from(base: "https://k.example", secret: "s3cret-value", username: "ann")
        )
        #expect(!address.description.contains("s3cret-value"))
        #expect(!address.debugDescription.contains("s3cret-value"))
        #expect(address.description.contains("redacted"))
    }

    @Test("An id cannot climb out of its route")
    func segment() throws {
        let address = try #require(KomgaAddress.from(base: "https://h", secret: "k"))
        #expect(address.fileURL(bookId: "../x y")?.absoluteString == "https://h/api/v1/books/..%2Fx%20y/file")
        for id in ["", ".", ".."] {
            #expect(throws: KomgaError.badAddress) { try KomgaAddress.segment(id) }
            #expect(address.fileURL(bookId: id) == nil)
        }
    }
}

struct KomgaClientTests {
    private func client(
        base: String? = nil,
        secret: String = "key",
        username: String? = nil,
        _ answer: @escaping @Sendable (URLRequest) -> KomgaStub.Answer
    ) throws -> KomgaClient {
        let host = "\(UUID().uuidString.lowercased()).example"
        let configuration = KomgaStub.session(host: host, answer: answer)
        let address = try #require(
            KomgaAddress.from(base: base ?? "https://\(host)", secret: secret, username: username)
        )
        return KomgaClient(address: address, configuration: configuration)
    }

    private func json(_ text: String, status: Int = 200) -> KomgaStub.Answer {
        .response(status: status, body: Data(text.utf8))
    }

    @Test("Connecting asks who the key belongs to, with the key in the header")
    func connects() async throws {
        let seen = Seen()
        let client = try client { request in
            seen.add(request)
            return self.json(#"{"id":"u1","email":"ada@example.com","roles":["USER"]}"#)
        }
        #expect(try await client.connect().username == "ada@example.com")
        #expect(seen.requests.map { $0.url?.path() } == ["/api/v2/users/me"])
        #expect(seen.requests[0].value(forHTTPHeaderField: "X-API-Key") == "key")
        #expect(seen.requests[0].value(forHTTPHeaderField: "Authorization") == nil)
    }

    @Test("A password goes as Basic")
    func basic() async throws {
        let seen = Seen()
        let client = try client(secret: "pw", username: "ann") { request in
            seen.add(request)
            return self.json(#"{"email":"ann@example.com"}"#)
        }
        _ = try await client.connect()
        #expect(seen.requests[0].value(forHTTPHeaderField: "Authorization") == "Basic YW5uOnB3")
        #expect(seen.requests[0].value(forHTTPHeaderField: "X-API-Key") == nil)
    }

    @Test("Libraries and series decode and ignore what they do not know")
    func listings() async throws {
        let seen = Seen()
        let client = try client { request in
            seen.add(request)
            if request.url?.path().hasSuffix("libraries") == true {
                return self.json(
                    #"""
                    [{"id":"L1","name":"Comics","root":"/d","unavailable":false,"x":1},
                     {"id":"L2","name":"Gone","unavailable":true}]
                    """#
                )
            }
            return self.json(
                #"""
                {"content":[{"id":"S1","libraryId":"L1","name":"saga","booksCount":3,"booksReadCount":1,
                 "metadata":{"title":"Saga","genres":["Sci-Fi"],"ageRating":null}}],
                 "number":0,"last":false,"totalElements":120}
                """#
            )
        }
        let libraries = try await client.libraries()
        #expect(libraries.map(\.name) == ["Comics", "Gone"])
        #expect(libraries[1].unavailable)

        let page = try await client.series(libraryId: "L1", page: 2)
        #expect(page.content.first?.title == "Saga")
        #expect(page.content.first?.metadata.genres == ["Sci-Fi"])
        #expect(page.hasMore)
        let last = try #require(seen.requests.last?.url)
        #expect(last.path() == "/api/v1/series")
        #expect(last.query() == "library_id=L1&page=2&size=50&sort=metadata.titleSort")
    }

    @Test("A series with no curated title shows its name")
    func titleFallback() throws {
        let series = try JSONDecoder().decode(KomgaSeries.self, from: Data(#"{"id":"S1","name":"saga"}"#.utf8))
        #expect(series.title == "saga")
    }

    @Test("Books carry progress and media state")
    func books() async throws {
        let seen = Seen()
        let client = try client { request in
            seen.add(request)
            return self.json(
                #"""
                {"content":[{"id":"B1","seriesId":"S1","name":"Saga 01","number":1,"sizeBytes":1000,
                 "media":{"status":"READY","mediaType":"application/vnd.comicbook+zip","pagesCount":30},
                 "metadata":{"title":"","number":"1","numberSort":1.0,"authors":[{"name":"Ann","role":"writer"}]},
                 "readProgress":{"page":12,"completed":false,"readDate":"2026-01-01T00:00:00Z"}},
                 {"id":"B2","media":{"status":"ERROR"}}],"last":true}
                """#
            )
        }
        let books = try await client.books(seriesId: "S1").content
        #expect(books[0].title == "Saga 01")
        #expect(books[0].readProgress?.page == 12)
        #expect(books[0].isServable)
        #expect(!books[1].isServable)
        #expect(books[1].readProgress == nil)
        let url = try #require(seen.requests.last?.url)
        #expect(url.path() == "/api/v1/series/S1/books")
        #expect(url.query() == "page=0&size=50&sort=metadata.numberSort")
    }

    @Test("Read lists and collections are listed and paged")
    func listsAndCollections() async throws {
        let seen = Seen()
        let client = try client { request in
            seen.add(request)
            return request.url?.path().contains("collections") == true
                ? self.json(#"{"content":[{"id":"C1","name":"Favourites","seriesIds":["S1"]}],"last":true}"#)
                : self.json(#"{"content":[{"id":"R1","name":"Event","bookIds":["B1","B2"]}],"last":true}"#)
        }
        #expect(try await client.readLists().content.first?.bookIds == ["B1", "B2"])
        _ = try await client.readListBooks(id: "R1", page: 1)
        #expect(try await client.collections().content.first?.name == "Favourites")
        _ = try await client.collectionSeries(id: "C1")
        let urls = seen.requests.compactMap(\.url).map { $0.path() + "?" + ($0.query() ?? "") }
        #expect(urls == [
            "/api/v1/readlists?page=0&size=50",
            "/api/v1/readlists/R1/books?page=1&size=50",
            "/api/v1/collections?page=0&size=50",
            "/api/v1/collections/C1/series?page=0&size=50",
        ])
    }

    @Test("Covers come through the client with the header")
    func covers() async throws {
        let seen = Seen()
        let client = try client { request in
            seen.add(request)
            return self.json("PNG")
        }
        #expect(String(bytes: try await client.seriesCover(id: "S1"), encoding: .utf8) == "PNG")
        _ = try await client.bookCover(id: "B1")
        _ = try await client.readListCover(id: "R1")
        _ = try await client.collectionCover(id: "C1")
        #expect(seen.requests.compactMap(\.url?.path) == [
            "/api/v1/series/S1/thumbnail", "/api/v1/books/B1/thumbnail",
            "/api/v1/readlists/R1/thumbnail", "/api/v1/collections/C1/thumbnail",
        ])
        #expect(seen.requests.allSatisfy { $0.value(forHTTPHeaderField: "X-API-Key") == "key" })
    }

    @Test("Progress is patched with page and completed, and unread is a delete")
    func progress() async throws {
        let seen = Seen()
        let client = try client { request in
            seen.add(request)
            return .response(status: 204, body: Data())
        }
        try await client.setProgress(bookId: "B1", page: 12, completed: false)
        try await client.setProgress(bookId: "B1", page: 30, completed: true)
        try await client.markRead(bookId: "B1")
        try await client.markUnread(bookId: "B1")
        let sent = seen.requests
        #expect(sent.map(\.httpMethod) == ["PATCH", "PATCH", "PATCH", "DELETE"])
        #expect(sent.allSatisfy { $0.url?.path() == "/api/v1/books/B1/read-progress" })
        #expect(KomgaStub.body(of: sent[0]) == #"{"completed":false,"page":12}"#)
        #expect(KomgaStub.body(of: sent[1]) == #"{"completed":true,"page":30}"#)
        #expect(KomgaStub.body(of: sent[2]) == #"{"completed":true}"#)
    }

    @Test("The download queue gets the header and an address without a secret")
    func download() throws {
        let address = try #require(KomgaAddress.from(base: "https://k.example", secret: "uniquekey"))
        let client = KomgaClient(address: address)
        #expect(client.authorization().name == "X-API-Key")
        #expect(address.fileURL(bookId: "B1")?.absoluteString.contains("uniquekey") == false)
    }

    // What goes wrong.

    @Test("A rejected secret is unauthorized")
    func unauthorized() async throws {
        for status in [401, 403] {
            let client = try client { _ in .response(status: status, body: Data()) }
            await #expect(throws: KomgaError.unauthorized) { _ = try await client.libraries() }
        }
    }

    @Test("A missing route and a server error are named apart")
    func statuses() async throws {
        let missing = try client { _ in .response(status: 404, body: Data()) }
        await #expect(throws: KomgaError.routeMissing(path: "v1/readlists")) { _ = try await missing.readLists() }
        let broken = try client { _ in .response(status: 500, body: Data()) }
        await #expect(throws: KomgaError.http(status: 500)) { _ = try await broken.libraries() }
    }

    @Test("A redirect is not followed, so the credential stays home")
    func redirect() async throws {
        let elsewhere = Seen()
        let other = "\(UUID().uuidString.lowercased()).example"
        _ = KomgaStub.session(host: other) { request in
            elsewhere.add(request)
            return .response(status: 200, body: Data("{}".utf8))
        }
        let target = try #require(URL(string: "https://\(other)/steal"))
        let client = try client { _ in .redirect(to: target) }
        await #expect(throws: KomgaError.http(status: 302)) { _ = try await client.libraries() }
        #expect(elsewhere.requests.isEmpty)
    }

    @Test("An answer that is not JSON is unexpected, not a crash")
    func notJson() async throws {
        let client = try client { _ in .response(status: 200, body: Data("<html>login</html>".utf8)) }
        await #expect(throws: KomgaError.unexpectedResponse) { _ = try await client.libraries() }
    }

    @Test("No answer is unreachable")
    func unreachable() async throws {
        let client = try client { _ in .failure }
        await #expect(throws: KomgaError.unreachable) { _ = try await client.libraries() }
    }

    @Test("Clear text to a public host sends nothing")
    func clearTextSendsNothing() async throws {
        let seen = Seen()
        let client = try client(base: "http://komga.example.com") { request in
            seen.add(request)
            return .response(status: 200, body: Data("[]".utf8))
        }
        await #expect(throws: KomgaError.clearTextCredentials) { _ = try await client.libraries() }
        #expect(seen.requests.isEmpty)
    }
}

private final class Seen: @unchecked Sendable {
    private let lock = NSLock()
    private var all: [URLRequest] = []

    var requests: [URLRequest] { lock.withLock { all } }

    func add(_ request: URLRequest) { lock.withLock { all.append(request) } }
}

/// A transport that answers from a closure, one per host. Keyed by host so two suites cannot
/// read each other's answers.
final class KomgaStub: URLProtocol {
    enum Answer {
        case response(status: Int, body: Data)
        /// A 302 the session is asked to follow, so the delegate's redirection hook runs.
        case redirect(to: URL)
        case failure
    }

    private static let lock = NSLock()
    nonisolated(unsafe) private static var answers: [String: @Sendable (URLRequest) -> Answer] = [:]

    static func session(
        host: String,
        answer: @escaping @Sendable (URLRequest) -> Answer
    ) -> URLSessionConfiguration {
        lock.withLock { answers[host] = answer }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [KomgaStub.self]
        return configuration
    }

    /// `URLSession` turns a body into a stream before a `URLProtocol` sees it, so reading the
    /// stream is the only way to see what was sent.
    static func body(of request: URLRequest) -> String? {
        guard let data = request.httpBody ?? drain(request.httpBodyStream) else { return nil }
        return String(bytes: data, encoding: .utf8)
    }

    private static func drain(_ stream: InputStream?) -> Data? {
        guard let stream else { return nil }
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buffer = [UInt8](repeating: 0, count: 1024)
        while stream.hasBytesAvailable {
            let read = stream.read(&buffer, maxLength: buffer.count)
            guard read > 0 else { break }
            data.append(contentsOf: buffer[..<read])
        }
        return data
    }

    override static func canInit(with request: URLRequest) -> Bool { true }

    override static func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let answer = request.url?.host().flatMap { host in Self.lock.withLock { Self.answers[host] } }?(request)
        switch answer {
        case let .redirect(to):
            guard let from = request.url,
                  let response = HTTPURLResponse(
                      url: from, statusCode: 302, httpVersion: "HTTP/1.1",
                      headerFields: ["Location": to.absoluteString]
                  )
            else { return client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse)) ?? () }
            var next = request
            next.url = to
            client?.urlProtocol(self, wasRedirectedTo: next, redirectResponse: response)
            // A client that declines the redirect is left with the 3xx answer itself.
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocolDidFinishLoading(self)
        case let .response(status, body):
            guard let url = request.url,
                  let response = HTTPURLResponse(
                      url: url, statusCode: status, httpVersion: "HTTP/1.1",
                      headerFields: ["Content-Type": "application/json"]
                  )
            else { return client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse)) ?? () }
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            if !body.isEmpty { client?.urlProtocol(self, didLoad: body) }
            client?.urlProtocolDidFinishLoading(self)
        case .failure, nil:
            client?.urlProtocol(self, didFailWithError: URLError(.cannotConnectToHost))
        }
    }

    override func stopLoading() {}
}
