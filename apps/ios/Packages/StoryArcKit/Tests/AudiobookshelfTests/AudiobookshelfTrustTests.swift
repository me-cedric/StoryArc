import Foundation
import Network
import Security
import Testing

import Catalogue
@testable import Audiobookshelf

/// `audiobookshelf-server`, certificate trust: a server with a private certificate is refused with
/// the certificate described, and accepted once that one certificate is pinned.
///
/// Every request carries a per-task delegate that refuses redirects, and that delegate is the one
/// the system asks about the certificate first. The second test is the proof that it forwards the
/// challenge to the trust rule: without the forwarding, a pinned certificate is still refused.
///
/// A real handshake against a self-signed certificate that `openssl` makes for the run, so no key
/// is kept in the repository. The server helper is the one in `KomgaTrustTests`, copied: two test
/// targets cannot share a file, and a third target for 90 lines costs more than it saves.
struct AudiobookshelfTrustTests {
    @Test("An untrusted certificate is refused and described, and nothing reached the server")
    func refused() async throws {
        let server = try await TLSServer.start()
        defer { server.stop() }

        do {
            _ = try await AudiobookshelfClient(pins: CertificatePins())
                .login(address: server.address, user: "ada", password: "lovelace")
            Issue.record("signed in without a pin")
        } catch AbsError.untrusted(let certificate) {
            #expect(certificate.host == "localhost")
        }
        // The handshake fails first, so neither a request nor the password reached the server.
        #expect(server.received.value == 0)
    }

    @Test("The same certificate signs in once it is pinned: the per-task delegate forwards the challenge")
    func pinned() async throws {
        let server = try await TLSServer.start()
        defer { server.stop() }

        let pins = CertificatePins()
        do {
            _ = try await AudiobookshelfClient(pins: pins)
                .login(address: server.address, user: "ada", password: "lovelace")
            Issue.record("signed in without a pin")
        } catch AbsError.untrusted(let certificate) {
            pins.pin(certificate.fingerprint, for: certificate.host)
        }

        let account = try await AudiobookshelfClient(pins: pins)
            .login(address: server.address, user: "ada", password: "lovelace")
        #expect(account.user == "ada")
        #expect(account.token == "tok-abs")
    }

    @Test("A pin for another certificate does not sign in")
    func wrongPin() async throws {
        let server = try await TLSServer.start()
        defer { server.stop() }

        let pins = CertificatePins()
        pins.pin("AA:BB", for: "localhost")
        do {
            _ = try await AudiobookshelfClient(pins: pins)
                .login(address: server.address, user: "ada", password: "lovelace")
            Issue.record("signed in on a pin for another certificate")
        } catch AbsError.untrusted {
            // The refusal is the answer.
        }
    }
}

/// An HTTPS server on localhost that answers every request with a sign-in.
private final class TLSServer: @unchecked Sendable {
    let listener: NWListener
    let received: Counter
    let address: URL

    private init(listener: NWListener, port: UInt16, received: Counter) throws {
        self.listener = listener
        self.received = received
        address = try #require(URL(string: "https://localhost:\(port)"))
    }

    func stop() { listener.cancel() }

    static func start() async throws -> TLSServer {
        let directory = FileManager.default.temporaryDirectory
            .appending(path: UUID().uuidString, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let bundle = directory.appending(path: "server.p12")
        try run("/usr/bin/openssl", [
            "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2", "-subj", "/CN=localhost",
            "-keyout", directory.appending(path: "k.pem").path, "-out", directory.appending(path: "c.pem").path,
        ])
        try run("/usr/bin/openssl", [
            "pkcs12", "-export", "-inkey", directory.appending(path: "k.pem").path,
            "-in", directory.appending(path: "c.pem").path, "-out", bundle.path, "-passout", "pass:x",
        ])

        var items: CFArray?
        let status = SecPKCS12Import(
            try Data(contentsOf: bundle) as CFData,
            [kSecImportExportPassphrase as String: "x", kSecImportToMemoryOnly as String: true] as CFDictionary,
            &items
        )
        #expect(status == errSecSuccess)
        let entry = try #require((items as? [[String: Any]])?.first)
        // swiftlint:disable:next force_cast
        let identity = try #require(entry[kSecImportItemIdentity as String]) as! SecIdentity

        let tls = NWProtocolTLS.Options()
        let local = try #require(sec_identity_create(identity))
        sec_protocol_options_set_local_identity(tls.securityProtocolOptions, local)
        let listener = try NWListener(using: NWParameters(tls: tls, tcp: .init()))
        let counter = Counter()
        listener.newConnectionHandler = { connection in
            connection.start(queue: .global())
            connection.receive(minimumIncompleteLength: 1, maximumLength: 65536) { _, _, _, _ in
                counter.increment()
                let body = #"{"user":{"username":"ada","token":"tok-abs"}}"#
                let head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                    + "Content-Length: \(body.utf8.count)\r\nConnection: close\r\n\r\n\(body)"
                connection.send(content: Data(head.utf8), completion: .contentProcessed { _ in connection.cancel() })
            }
        }
        let port = try await listening(listener)
        return try TLSServer(listener: listener, port: port, received: counter)
    }

    private static func listening(_ listener: NWListener) async throws -> UInt16 {
        try await withCheckedThrowingContinuation { continuation in
            let once = Once()
            listener.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    if once.first(), let port = listener.port?.rawValue { continuation.resume(returning: port) }
                case let .failed(error):
                    if once.first() { continuation.resume(throwing: error) }
                default: break
                }
            }
            listener.start(queue: .global())
        }
    }

    private static func run(_ tool: String, _ arguments: [String]) throws {
        let process = Process()
        process.executableURL = URL(fileURLWithPath: tool)
        process.arguments = arguments
        process.standardError = FileHandle.nullDevice
        try process.run()
        process.waitUntilExit()
        #expect(process.terminationStatus == 0)
    }
}

private final class Once: @unchecked Sendable {
    private let lock = NSLock()
    private var done = false

    func first() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        defer { done = true }
        return !done
    }
}

private final class Counter: @unchecked Sendable {
    private let lock = NSLock()
    private var count = 0

    var value: Int { lock.withLock { count } }

    func increment() { lock.withLock { count += 1 } }
}
