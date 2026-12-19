public import SwiftUI

internal import Catalogue
internal import DesignSystem
public import StoryArcCore

/// Adding a WebDAV folder: an address, and a user name and password when the server wants them.
/// The certificate warning is ``CatalogueCertificateWarning``, the one an OPDS catalogue shows.
public struct WebDavSheet: View {
    @Environment(\.theme) private var theme
    @Environment(\.dismiss) private var dismiss

    private let connection: WebDavConnection
    private let onAdd: (Source) -> Void

    private enum Field { case address, user, password }
    @FocusState private var field: Field?

    public init(connection: WebDavConnection, onAdd: @escaping (Source) -> Void) {
        self.connection = connection
        self.onAdd = onAdd
    }

    public var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField(
                        String(localized: "webdav.address.label", bundle: .module.inChosenLanguage, locale: .storyArc),
                        text: Binding(get: { connection.address }, set: { connection.address = $0 }),
                        // Verbatim: a localised `Text` turns the URL into a link, drawn blue like a typed value.
                        prompt: Text(verbatim: String(
                            localized: "webdav.address.prompt", bundle: .module.inChosenLanguage, locale: .storyArc
                        ))
                    )
                    .autocorrectionDisabled()
                    #if os(iOS)
                    .textInputAutocapitalization(.never)
                    .keyboardType(.URL)
                    .submitLabel(.next)
                    #endif
                    .focused($field, equals: .address)
                    .onSubmit { field = .user }
                } footer: {
                    Text("webdav.address.hint", bundle: .module)
                }

                Section {
                    TextField(
                        String(localized: "webdav.user", bundle: .module.inChosenLanguage, locale: .storyArc),
                        text: Binding(get: { connection.user }, set: { connection.user = $0 })
                    )
                    .autocorrectionDisabled()
                    .textContentType(.username)
                    #if os(iOS)
                    .textInputAutocapitalization(.never)
                    .submitLabel(.next)
                    #endif
                    .focused($field, equals: .user)
                    .onSubmit { field = .password }

                    SecureField(
                        String(localized: "catalogue.signIn.password",
                               bundle: .module.inChosenLanguage, locale: .storyArc),
                        text: Binding(get: { connection.password }, set: { connection.password = $0 })
                    )
                    .textContentType(.password)
                    #if os(iOS)
                    .submitLabel(.go)
                    #endif
                    .focused($field, equals: .password)
                    .onSubmit(submit)
                } footer: {
                    Text("catalogue.signIn.stored", bundle: .module)
                }

                Section {
                    // Shaped like the one action on the form, as `SmbSheet` explains.
                    Button(action: submit) {
                        Text("catalogue.connect", bundle: .module)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, StoryArcSpace.xs)
                    }
                    .buttonStyle(.glassProminent)
                    .controlSize(.large)
                    .tint(theme.accent)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets())
                    .disabled(!connection.canConnect)

                    outcome
                }
            }
            .scrollsAboveKeyboard()
            .navigationTitle(Text("webdav.title", bundle: .module))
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

    @ViewBuilder
    private var outcome: some View {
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
        case let .confirmed(name):
            Label {
                Text("catalogue.confirmed \(name)", bundle: .module)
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
                Text("catalogue.add", bundle: .module)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, StoryArcSpace.xs)
            }
            .buttonStyle(.borderedProminent)
            .tint(theme.accent)
        case let .failed(message):
            CatalogueFailure(message: message, onRetry: submit)
        }
    }
}
