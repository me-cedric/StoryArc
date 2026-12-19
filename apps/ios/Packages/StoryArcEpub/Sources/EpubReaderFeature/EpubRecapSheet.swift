internal import SwiftUI

internal import DesignSystem
internal import StoryArcCore

// `ebook-reader`, *Story so far*: the row, the offer and the sheet. The work is in
// `EpubStorySoFar.swift`.
extension EpubReaderView {

    /// Absent, not disabled, when the model is unavailable: no error, no explanation.
    @ViewBuilder
    var recapRow: some View {
        if model.canRecap {
            Button {
                isShowingMenu = false
                model.isShowingRecap = true
            } label: {
                Label {
                    Text("recap.row", bundle: .module)
                } icon: {
                    Image(systemName: "text.book.closed")
                }
            }
        }
    }
}

/// Plain text in a system sheet. Closing it cancels the work, because `.task` ends.
struct RecapSheet: View {
    @Environment(\.theme) private var theme
    let model: EpubReaderModel
    /// False for a snapshot that draws a state it set, so the task does not replace it.
    var makesRecap = true

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    switch model.recap {
                    case .idle, .working:
                        ProgressView { Text("recap.working", bundle: .module) }
                    case let .done(recap):
                        Text(verbatim: recap.text)
                        if recap.isPartial {
                            Text("recap.partial", bundle: .module).foregroundStyle(theme.palette.textSecondary)
                        }
                        Text("recap.label", bundle: .module)
                            .font(.footnote)
                            .foregroundStyle(theme.palette.textSecondary)
                    case .failed:
                        Text("recap.failed", bundle: .module)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding()
            }
            .navigationTitle(Text("recap.title", bundle: .module))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button { model.isShowingRecap = false } label: {
                        Text("epub.menu.done", bundle: .module)
                    }
                }
            }
        }
        .presentationDetents([.medium, .large])
        .task { if makesRecap { await model.makeRecap() } }
    }
}

/// The recap sheet, and the one offer after a gap of 7 days or more, in a system alert the
/// reader can decline. State is on the model so the menu row can open the sheet.
struct RecapPresentation: ViewModifier {
    @Bindable var model: EpubReaderModel

    func body(content: Content) -> some View {
        content
            .sheet(isPresented: $model.isShowingRecap) { RecapSheet(model: model) }
            .alert(Text("recap.offer.title", bundle: .module), isPresented: $model.recapOffer) {
                Button { model.isShowingRecap = true } label: { Text("recap.offer.accept", bundle: .module) }
                Button(role: .cancel) {} label: { Text("recap.offer.decline", bundle: .module) }
            } message: {
                Text("recap.offer.message", bundle: .module)
            }
    }
}
