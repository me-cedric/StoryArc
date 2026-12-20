internal import SwiftUI

internal import Catalogue
internal import DesignSystem
internal import Kosync
internal import Persistence

/// The one KOReader sync server: address, user name and password, and a test.
///
/// `reading-progress`, "Sync through a KOReader sync server". The password is turned into
/// KOReader's key at once and only the key is stored, in the Keychain. The status line is grey
/// text, never red: an unreachable server is a normal state and reading goes on without it.
/// Android's `KosyncRows` is the same section.
struct KosyncSettingsSection: View {
    @Environment(\.theme) private var theme

    @State private var account: KosyncAccount?
    @State private var address = ""
    @State private var user = ""
    @State private var password = ""
    @State private var status = KosyncSync.status
    @State private var untrusted: UntrustedCertificate?
    @State private var isConfirmingOff = false

    private let store = KosyncSync.accounts

    var body: some View {
        Section {
            if let account {
                LabeledContent {
                    Text(account.user)
                } label: {
                    Text(account.address.absoluteString)
                }
                Button { Task { await test(account) } } label: { Text("kosync.test", bundle: .module) }
                Button(role: .destructive) { isConfirmingOff = true } label: { Text("kosync.remove", bundle: .module) }
            } else {
                field("kosync.address", text: $address)
                    #if os(iOS)
                    .keyboardType(.URL)
                    .textContentType(.URL)
                    #endif
                field("kosync.user", text: $user)
                SecureField(text: $password) { Text("kosync.password", bundle: .module) }
                Button { save() } label: { Text("kosync.save", bundle: .module) }
            }
            if let untrusted {
                Text("kosync.untrusted \(untrusted.host) \(untrusted.fingerprint)", bundle: .module)
                    .textRole(.footnote)
                    .foregroundStyle(theme.palette.textSecondary)
                Button { trust(untrusted) } label: { Text("kosync.trust", bundle: .module) }
            } else if let line = Self.statusLine(status) {
                Text(line, bundle: .module)
                    .textRole(.footnote)
                    .foregroundStyle(theme.palette.textSecondary)
            }
        } header: {
            Text("kosync.title", bundle: .module)
        } footer: {
            Text("kosync.about", bundle: .module)
        }
        .confirmationDialog(
            Text("kosync.remove.confirm", bundle: .module),
            isPresented: $isConfirmingOff,
            titleVisibility: .visible
        ) {
            Button(role: .destructive) { turnOff() } label: { Text("kosync.remove", bundle: .module) }
            Button(role: .cancel) {} label: { Text("downloads.cancel", bundle: .module) }
        } message: {
            Text("kosync.remove.body", bundle: .module)
        }
        .task { account = store.load() }
    }

    private func field(_ key: LocalizedStringKey, text: Binding<String>) -> some View {
        TextField(text: text) { Text(key, bundle: .module) }
            #if os(iOS)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            #endif
    }

    private func save() {
        guard let url = Self.address(address), !user.trimmingCharacters(in: .whitespaces).isEmpty, !password.isEmpty
        else { return }
        let made = KosyncAccount(
            address: url, user: user.trimmingCharacters(in: .whitespaces),
            key: KosyncAccount.key(forPassword: password), deviceID: UUID().uuidString)
        guard store.save(made) else { return }
        account = made
        password = ""
        Task { await test(made) }
    }

    private func turnOff() {
        store.clear()
        account = nil
        untrusted = nil
    }

    private func test(_ target: KosyncAccount) async {
        let failure = await KosyncSync.check(target)
        status = KosyncSync.status
        if case let .untrusted(certificate) = failure { untrusted = certificate } else { untrusted = nil }
    }

    private func trust(_ certificate: UntrustedCertificate) {
        KosyncClient.defaultPins.pin(certificate.fingerprint, for: certificate.host)
        // Written now: a reader who accepts and then leaves has still decided.
        CertificatePinStore().pin(certificate.fingerprint, for: certificate.host)
        untrusted = nil
        if let account { Task { await test(account) } }
    }

    /// The address as a URL, or nil for one that names no web host or would send the key in clear text to a public one.
    static func address(_ text: String) -> URL? {
        guard let url = URL(string: text.trimmingCharacters(in: .whitespaces)),
              KosyncAccount.accepts(url), url.host() != nil
        else { return nil }
        return url
    }

    /// The status sentence, or nil when there is nothing to say. Lifted out of the view so a test
    /// reads which sentence each state draws.
    static func statusLine(_ status: KosyncStatus) -> LocalizedStringKey? {
        switch status {
        case .idle: nil
        case .reachable: "kosync.status.reachable"
        case .unreachable: "kosync.status.unreachable"
        case .refused: "kosync.status.refused"
        }
    }
}
