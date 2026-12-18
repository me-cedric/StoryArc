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
