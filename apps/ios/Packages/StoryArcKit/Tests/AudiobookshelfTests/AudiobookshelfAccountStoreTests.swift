import Foundation
import Persistence
import Testing

@testable import Audiobookshelf

/// The account a reader added: address and user plain, the token in the Keychain.
@Suite("Audiobookshelf account storage")
struct AudiobookshelfAccountStoreTests {

    private func store() -> AudiobookshelfAccountStore {
        AudiobookshelfAccountStore(
            defaults: UserDefaults(suiteName: "abs.tests.\(UUID().uuidString)") ?? .standard,
            credentials: CredentialStore(service: "app.storyarc.tests.\(UUID().uuidString)")
        )
    }

    @Test("No account is stored at first")
    func none() {
        #expect(store().load() == nil)
    }

    @Test("A saved account reads back, and the token is not in the defaults")
    func roundTrip() throws {
        let store = store()
        let address = try #require(URL(string: "https://abs.example"))
        let account = AudiobookshelfAccount(address: address, user: "ann", token: "tok-secret")
        #expect(store.save(account))
        #expect(store.load() == account)
        let leaked = store.defaults.dictionaryRepresentation().values.contains { "\($0)".contains("tok-secret") }
        #expect(!leaked)
        store.clear()
        #expect(store.load() == nil)
    }
}
