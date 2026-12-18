import Foundation
import Persistence
import Testing

@testable import Kosync

/// The account a reader typed: address and user plain, the key in the Keychain.
@Suite("KOReader sync account storage")
struct KosyncAccountStoreTests {

    private func store() -> KosyncAccountStore {
        KosyncAccountStore(
            defaults: UserDefaults(suiteName: "kosync.tests.\(UUID().uuidString)") ?? .standard,
            credentials: CredentialStore(service: "app.storyarc.tests.\(UUID().uuidString)")
        )
    }

    @Test("No account is stored at first")
    func none() {
        #expect(store().load() == nil)
    }

    @Test("A saved account reads back, and the key is not in the defaults")
    func roundTrip() throws {
        let store = store()
        let address = try #require(URL(string: "https://k.example"))
        let account = KosyncAccount(address: address, user: "ann", key: "abc123", deviceID: "d")
        #expect(store.save(account))
        #expect(store.load() == account)
        let leaked = store.defaults.dictionaryRepresentation().values.contains { "\($0)".contains("abc123") }
        #expect(!leaked)
        store.clear()
        #expect(store.load() == nil)
    }
}
