import Foundation
import Network
import Security
import Testing

import Catalogue
@testable import Kavita

/// `kavita-server`, "Kavita certificate trust": a server with a private certificate is
/// refused with the certificate described, and accepted once that one certificate is pinned.
///
/// A real handshake against a self-signed certificate that `openssl` makes for the run, so
/// no key is kept in the repository. Android's `KavitaTrustTest` makes the same claims.
struct KavitaTrustTests {
    @Test("An untrusted certificate is refused and described")
    func refused() async throws {
        let server = try await TLSServer.start()
        defer { server.stop() }

        let client = KavitaClient(address: server.address, pins: CertificatePins())
        do {
            _ = try await client.connect()
            Issue.record("connected without a pin")
        } catch KavitaError.untrusted(let certificate) {
            #expect(certificate.host == "localhost")
        }
    }

    @Test("The same certificate connects once it is pinned")
    func pinned() async throws {
        let server = try await TLSServer.start()
        defer { server.stop() }

        let pins = CertificatePins()
        do {
            _ = try await KavitaClient(address: server.address, pins: pins).connect()
            Issue.record("connected without a pin")
        } catch KavitaError.untrusted(let certificate) {
            pins.pin(certificate.fingerprint, for: certificate.host)
        }

        let identity = try await KavitaClient(address: server.address, pins: pins).connect()
        #expect(identity.username == "ada")
    }

    @Test("A pin for another certificate does not connect")
    func wrongPin() async throws {
        let server = try await TLSServer.start()
        defer { server.stop() }

        let pins = CertificatePins()
        pins.pin("AA:BB", for: "localhost")
        do {
            _ = try await KavitaClient(address: server.address, pins: pins).connect()
            Issue.record("connected on a pin for another certificate")
        } catch KavitaError.untrusted {
            // The refusal is the answer.
        }
    }
}

/// An HTTPS server on localhost that answers every request with a Kavita sign-in.
private final class TLSServer: @unchecked Sendable {
    let listener: NWListener
    let address: KavitaAddress

    private init(listener: NWListener, port: UInt16) throws {
        self.listener = listener
        address = try #require(KavitaAddress.from(base: "https://localhost:\(port)", apiKey: "key"))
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
        listener.newConnectionHandler = { connection in
            connection.start(queue: .global())
            connection.receive(minimumIncompleteLength: 1, maximumLength: 65536) { _, _, _, _ in
                let body = #"{"username":"ada","token":"t","apiKey":"key"}"#
                let head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                    + "Content-Length: \(body.utf8.count)\r\nConnection: close\r\n\r\n\(body)"
                connection.send(content: Data(head.utf8), completion: .contentProcessed { _ in connection.cancel() })
            }
        }
        let port: UInt16 = try await withCheckedThrowingContinuation { continuation in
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
        return try TLSServer(listener: listener, port: port)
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
