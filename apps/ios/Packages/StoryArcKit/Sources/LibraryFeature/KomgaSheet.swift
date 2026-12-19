public import SwiftUI

internal import DesignSystem
internal import Komga
public import StoryArcCore

/// Adding a Komga server. The same shape as ``KavitaSheet``: an address, a proof of identity,
/// and a confirmation before anything is saved.
public struct KomgaSheet: View {
    @Environment(\.theme) private var theme
    @Environment(\.dismiss) private var dismiss

    private enum Field { case address, user, secret }

    @FocusState private var field: Field?
    private let connection: KomgaConnection
    private let onAdd: (Source) -> Void

    public init(connection: KomgaConnection, onAdd: @escaping (Source) -> Void) {
        self.connection = connection
        self.onAdd = onAdd
    }

    public var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: StoryArcSpace.lg) {
                    textField("kavita.address.label", prompt: "komga.address.prompt", hint: "komga.address.hint",
                              text: \.address, field: .address)
                    textField("komga.user.label", prompt: "komga.user.label", hint: "komga.user.hint",
                              text: \.username, field: .user)
                    secretField

                    Button(action: submit) {
                        Text("kavita.connect", bundle: .module)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, StoryArcSpace.xs)
                    }
                    .buttonStyle(.glassProminent)
                    .controlSize(.large)
                    .tint(theme.accent)
                    .disabled(!connection.canConnect)

                    switch connection.step {
                    case .entering:
                        EmptyView()
                    case .connecting:
                        Label {
                            Text("catalogue.connecting", bundle: .module)
                        } icon: {
                            ProgressView()
                        }
                        .textRole(.subheadline)
                        .foregroundStyle(theme.palette.textSecondary)
                    case let .untrusted(certificate):
                        CatalogueCertificateWarning(certificate: certificate) {
                            Task { await connection.trustCertificate() }
                        }
                    case let .confirmed(identity):
                        confirmation(identity)
                    case let .failed(message):
                        CatalogueFailure(message: message) {
                            Task { await connection.connect() }
                        }
                    }
                }
                .padding(StoryArcSpace.gutter)
            }
            .background(theme.palette.surfaceCanvas)
            .scrollsAboveKeyboard()
            .navigationTitle(Text("komga.title", bundle: .module))
            #if os(iOS)
            .navigationBarTitleDisplayMode(.inline)
            #endif
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(role: .cancel) { dismiss() }
                }
            }
        }
    }

    private func submit() {
        guard connection.canConnect else { return }
        Task { await connection.connect() }
    }

    private func textField(
        _ label: LocalizedStringKey, prompt: LocalizedStringKey, hint: LocalizedStringKey,
        text: ReferenceWritableKeyPath<KomgaConnection, String>, field target: Field
    ) -> some View {
        VStack(alignment: .leading, spacing: StoryArcSpace.sm) {
            Text(label, bundle: .module)
                .textRole(.headline)
                .foregroundStyle(theme.palette.textPrimary)
            TextField(
                text: Binding(get: { connection[keyPath: text] }, set: { connection[keyPath: text] = $0 }),
                prompt: Text(prompt, bundle: .module)
            ) {
                Text(label, bundle: .module)
            }
            .labelsHidden()
            .accessibilityLabel(Text(label, bundle: .module))
            .accessibilityHint(Text(hint, bundle: .module))
            .textFieldStyle(.roundedBorder)
            .autocorrectionDisabled()
            #if os(iOS)
            .textInputAutocapitalization(.never)
            .keyboardType(target == .address ? .URL : .default)
            .submitLabel(.next)
            #endif
            .focused($field, equals: target)
            .onSubmit { field = target == .address ? .user : .secret }

            Text(hint, bundle: .module)
                .textRole(.footnote)
                .foregroundStyle(theme.palette.textSecondary)
                .accessibilityHidden(true)
        }
    }

    private var secretField: some View {
        VStack(alignment: .leading, spacing: StoryArcSpace.sm) {
            Text("komga.secret.label", bundle: .module)
                .textRole(.headline)
                .foregroundStyle(theme.palette.textPrimary)
            SecureField(
                text: Binding(get: { connection.secret }, set: { connection.secret = $0 }),
                prompt: Text("komga.secret.label", bundle: .module)
            ) {
                Text("komga.secret.label", bundle: .module)
            }
            .labelsHidden()
            .accessibilityLabel(Text("komga.secret.label", bundle: .module))
            .accessibilityHint(Text("komga.secret.hint", bundle: .module))
            .textFieldStyle(.roundedBorder)
            #if os(iOS)
            .submitLabel(.go)
            #endif
            .focused($field, equals: .secret)
            .onSubmit(submit)

            Text("komga.secret.hint", bundle: .module)
                .textRole(.footnote)
                .foregroundStyle(theme.palette.textSecondary)
                .accessibilityHidden(true)
        }
    }

    private func confirmation(_ identity: KomgaIdentity) -> some View {
        VStack(alignment: .leading, spacing: StoryArcSpace.md) {
            Label {
                Text("kavita.confirmed \(identity.username)", bundle: .module)
                    .textRole(.headline)
                    .foregroundStyle(theme.palette.textPrimary)
            } icon: {
                Image(systemName: "checkmark.circle.fill")
                    .foregroundStyle(StoryArcColor.Status.success)
            }

            Button {
                guard let source = connection.source() else { return }
                onAdd(source)
                dismiss()
            } label: {
                Text("kavita.add", bundle: .module)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, StoryArcSpace.xs)
            }
            .buttonStyle(.borderedProminent)
            .tint(theme.accent)
        }
    }
}
