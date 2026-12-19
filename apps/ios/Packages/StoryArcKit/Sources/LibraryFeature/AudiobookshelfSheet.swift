public import SwiftUI

internal import DesignSystem
internal import Audiobookshelf
public import StoryArcCore

/// Adding an Audiobookshelf server. The same shape as ``KomgaSheet``: an address, a proof of identity,
/// and a confirmation before anything is saved.
public struct AudiobookshelfSheet: View {
    @Environment(\.theme) private var theme
    @Environment(\.dismiss) private var dismiss

    private enum Field { case address, user, secret }

    @FocusState private var field: Field?
    private let connection: AudiobookshelfConnection
    private let onAdd: (Source) -> Void

    public init(connection: AudiobookshelfConnection, onAdd: @escaping (Source) -> Void) {
        self.connection = connection
        self.onAdd = onAdd
    }

    public var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: StoryArcSpace.lg) {
                    textField("kavita.address.label", prompt: "audiobookshelf.address.prompt",
                              hint: "audiobookshelf.address.hint", text: \.address, field: .address)
                    textField("audiobookshelf.user.label", prompt: "audiobookshelf.user.label",
                              hint: "audiobookshelf.user.hint", text: \.username, field: .user)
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
                    case let .confirmed(account):
                        confirmation(account)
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
            .navigationTitle(Text("audiobookshelf.title", bundle: .module))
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
        text: ReferenceWritableKeyPath<AudiobookshelfConnection, String>, field target: Field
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
            Text("audiobookshelf.password.label", bundle: .module)
                .textRole(.headline)
                .foregroundStyle(theme.palette.textPrimary)
            SecureField(
                text: Binding(get: { connection.password }, set: { connection.password = $0 }),
                prompt: Text("audiobookshelf.password.label", bundle: .module)
            ) {
                Text("audiobookshelf.password.label", bundle: .module)
            }
            .labelsHidden()
            .accessibilityLabel(Text("audiobookshelf.password.label", bundle: .module))
            .accessibilityHint(Text("audiobookshelf.password.hint", bundle: .module))
            .textFieldStyle(.roundedBorder)
            #if os(iOS)
            .submitLabel(.go)
            #endif
            .focused($field, equals: .secret)
            .onSubmit(submit)

            Text("audiobookshelf.password.hint", bundle: .module)
                .textRole(.footnote)
                .foregroundStyle(theme.palette.textSecondary)
                .accessibilityHidden(true)
        }
    }

    private func confirmation(_ account: AudiobookshelfAccount) -> some View {
        VStack(alignment: .leading, spacing: StoryArcSpace.md) {
            Label {
                Text("kavita.confirmed \(account.user)", bundle: .module)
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
