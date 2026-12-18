public import SwiftUI

internal import Catalogue
internal import DesignSystem
internal import Smb
public import StoryArcCore

/// A WebDAV folder, browsed folder by folder: the folders to go into, and the publications to
/// open. A file is read where it lies, by the ranged reader that already sends this source's
/// credential. A PDF, which PDFKit wants whole, is taken from the library page, as any
/// `https` row is. Android's `WebDavBrowserScreen` is its twin.
public struct WebDavBrowserView: View {
    @Environment(\.theme) private var theme

    private let title: String
    private let address: WebDavAddress
    private let path: String
    private let sourceID: UUID
    private let pins: CertificatePins
    private let onOpen: (Publication, URL) -> Void

    @State private var rows: [WebDavBrowsing.Row] = []
    @State private var failure: String?

    init(
        title: String,
        address: WebDavAddress,
        path: String? = nil,
        sourceID: UUID,
        pins: CertificatePins,
        onOpen: @escaping (Publication, URL) -> Void
    ) {
        self.title = title
        self.address = address
        self.path = path ?? address.rootPath
        self.sourceID = sourceID
        self.pins = pins
        self.onOpen = onOpen
    }

    public var body: some View {
        List {
            if let failure {
                Text(failure)
                    .textRole(.footnote)
                    .foregroundStyle(theme.palette.textSecondary)
            }
            ForEach(rows) { row in
                switch row {
                case let .folder(entry):
                    NavigationLink {
                        WebDavBrowserView(
                            title: title, address: address, path: entry.path,
                            sourceID: sourceID, pins: pins, onOpen: onOpen
                        )
                    } label: {
                        Label(entry.name, systemImage: "folder")
                    }
                case let .publication(entry, publication, url):
                    Button { onOpen(publication, url) } label: {
                        VStack(alignment: .leading) {
                            Label(entry.name, systemImage: "book")
                                .foregroundStyle(theme.palette.textPrimary)
                            if !publication.isOpenable {
                                Text("library.cell.cannotOpen", bundle: .module)
                                    .textRole(.footnote)
                                    .foregroundStyle(theme.palette.textSecondary)
                            }
                        }
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .disabled(!publication.isOpenable)
                }
            }
        }
        .navigationTitle(path == address.rootPath ? title : (path.split(separator: "/").last.map(String.init) ?? title))
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .task(id: path) {
            guard rows.isEmpty else { return }
            do {
                let entries = try await WebDavClient(address: address, pins: pins).list(path)
                rows = WebDavBrowsing.rows(entries, source: sourceID, address: address, folder: path)
                failure = nil
            } catch let error as WebDavError {
                failure = WebDavConnection.describe(error)
            } catch {
                failure = WebDavConnection.describe(.unreachable)
            }
        }
    }
}

/// What a folder listing shows: the folders first, then the files this app can name as a
/// publication. Pure, so a host test asserts it. A file of another kind is not drawn.
enum WebDavBrowsing {
    enum Row: Identifiable {
        case folder(WebDavEntry)
        case publication(WebDavEntry, Publication, URL)

        var id: String {
            switch self {
            case let .folder(entry), let .publication(entry, _, _): entry.path
            }
        }
    }

    static func rows(_ entries: [WebDavEntry], source: UUID, address: WebDavAddress, folder: String) -> [Row] {
        func byName(_ left: WebDavEntry, _ right: WebDavEntry) -> Bool {
            left.name.localizedStandardCompare(right.name) == .orderedAscending
        }
        let folders = entries.filter(\.isDirectory).sorted(by: byName).map(Row.folder)
        let files = entries.filter { !$0.isDirectory }.sorted(by: byName).compactMap { entry -> Row? in
            guard let url = address.url(for: entry.path),
                  let publication = SmbContributor.publication(
                      source: source,
                      entry: SmbEntry(name: entry.name, path: entry.path, isDirectory: false, length: entry.length),
                      location: url,
                      folder: folder
                  )
            else { return nil }
            return .publication(entry, publication.filed(under: source), url)
        }
        return folders + files
    }
}
