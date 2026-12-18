import Foundation
import Network
import Security
import Testing

import Catalogue
@testable import Komga

/// `komga-server`, certificate trust: a server with a private certificate is
/// refused with the certificate described, and accepted once that one certificate is pinned.
///
/// A real handshake against a self-signed certificate that `openssl` makes for the run, so
/// no key is kept in the repository. Android's `KomgaTrustTest` makes the same claims.
struct KomgaTrustTests {
    @Test("An untrusted certificate is refused and described")
    func refused() async throws {
        let server = try await TLSServer.start()
        defer { server.stop() }

        let client = KomgaClient(address: server.address, pins: CertificatePins())
        do {
            _ = try await client.connect()
            Issue.record("connected without a pin")
        } catch KomgaError.untrusted(let certificate) {
            #expect(certificate.host == "localhost")
        }
        // The handshake fails first, so neither a request nor the key reached the server.
        #expect(server.received.value == 0)
    }

    @Test("The same certificate connects once it is pinned")
    func pinned() async throws {
        let server = try await TLSServer.start()
        defer { server.stop() }

        let pins = CertificatePins()
        do {
            _ = try await KomgaClient(address: server.address, pins: pins).connect()
            Issue.record("connected without a pin")
        } catch KomgaError.untrusted(let certificate) {
            pins.pin(certificate.fingerprint, for: certificate.host)
        }

        let identity = try await KomgaClient(address: server.address, pins: pins).connect()
        #expect(identity.username == "ada@example.com")
    }

    @Test("A pin for another certificate does not connect")
    func wrongPin() async throws {
        let server = try await TLSServer.start()
        defer { server.stop() }

        let pins = CertificatePins()
        pins.pin("AA:BB", for: "localhost")
        do {
            _ = try await KomgaClient(address: server.address, pins: pins).connect()
            Issue.record("connected on a pin for another certificate")
        } catch KomgaError.untrusted {
            // The refusal is the answer.
        }
    }
}

/// An HTTPS server on localhost that answers every request with a Komga account.
private final class TLSServer: @unchecked Sendable {
    let listener: NWListener
    let received: Counter
    let address: KomgaAddress

    private init(listener: NWListener, port: UInt16, received: Counter) throws {
        self.listener = listener
        self.received = received
        address = try #require(KomgaAddress.from(base: "https://localhost:\(port)", secret: "key"))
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
                let body = #"{"email":"ada@example.com"}"#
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
