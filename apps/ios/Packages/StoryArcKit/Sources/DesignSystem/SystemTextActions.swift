public import SwiftUI

internal import Translation
#if os(iOS)
internal import UIKit
#endif

// Look Up and Translate for a selected word or passage.
//
// `ebook-reader`: both are offered on a selection, and both are the system's own sheets. The
// text goes to the system dictionary and to on-device translation; the app adds no network
// call and no word list.
/// Selected words waiting to go to the system's dictionary or translator.
public enum SystemText: Equatable, Sendable {
    case lookUp(String)
    case translate(String)
}

extension View {
    /// Presents the system sheet that the request names, and clears the request when it closes.
    public func systemTextSheets(_ request: Binding<SystemText?>) -> some View {
        let lookUp = Binding<String?>(
            get: { if case .lookUp(let term) = request.wrappedValue { term } else { nil } },
            set: { if $0 == nil { request.wrappedValue = nil } }
        )
        let translate = Binding<String?>(
            get: { if case .translate(let text) = request.wrappedValue { text } else { nil } },
            set: { if $0 == nil { request.wrappedValue = nil } }
        )
        return self.systemLookUp(lookUp).systemTranslation(translate)
    }

    /// The system dictionary sheet (`UIReferenceLibraryViewController`). iOS only: the host
    /// build for macOS has no such controller, so there it draws nothing.
    private func systemLookUp(_ term: Binding<String?>) -> some View {
        #if os(iOS)
        sheet(isPresented: term.isPresent) {
            SystemDictionary(term: term.wrappedValue ?? "").ignoresSafeArea()
        }
        #else
        self
        #endif
    }

    /// The system translation sheet.
    private func systemTranslation(_ text: Binding<String?>) -> some View {
        translationPresentation(isPresented: text.isPresent, text: text.wrappedValue ?? "")
    }
}

extension Binding where Value == String? {
    fileprivate var isPresent: Binding<Bool> {
        Binding<Bool>(
            get: { wrappedValue != nil },
            set: { if !$0 { wrappedValue = nil } }
        )
    }
}

#if os(iOS)
private struct SystemDictionary: UIViewControllerRepresentable {
    let term: String

    func makeUIViewController(context: Context) -> UIReferenceLibraryViewController {
        UIReferenceLibraryViewController(term: term)
    }

    func updateUIViewController(_ controller: UIReferenceLibraryViewController, context: Context) {}
}
#endif
