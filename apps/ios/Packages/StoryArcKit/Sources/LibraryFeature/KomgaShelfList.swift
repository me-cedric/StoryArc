public import SwiftUI

internal import DesignSystem
internal import Komga
public import Persistence
public import StoryArcCore

/// A server's read lists, or its collections, as covers. Opening a read list lists its books in
/// the server's order; opening a collection lists its series.
///
/// A 404 on these routes is a server that cannot list them, and the sentence is said here, at
/// this screen, and nowhere else. Android's `KomgaShelfScreen` is the twin.
struct KomgaShelfList: View {
    enum Kind { case readLists, collections }

    @Environment(\.theme) private var theme

    let kind: Kind
    let client: KomgaClient
    let source: Source
    let address: KomgaAddress
    let store: KomgaProgressStore
    let progress: ProgressStore?
    let onOpen: (Publication, URL) -> Void

    @State private var lists: KomgaPager<KomgaShelf>?

    private let columns = [GridItem(.adaptive(minimum: 120), spacing: StoryArcSpace.md)]

    var body: some View {
        ScrollView {
            if let pager = lists {
                if let failure = pager.failure {
                    Text(KomgaMessage.ofLists(failure, source: source.displayName))
                        .textRole(.footnote)
                        .foregroundStyle(theme.palette.textPrimary)
                        .padding(StoryArcSpace.gutter)
                } else if pager.hasLoaded, pager.items.isEmpty {
                    Text("kavita.empty", bundle: .module)
                        .textRole(.footnote)
                        .foregroundStyle(theme.palette.textSecondary)
                        .padding(StoryArcSpace.gutter)
                }
                LazyVGrid(columns: columns, spacing: StoryArcSpace.md) {
                    ForEach(pager.items) { shelf in
                        NavigationLink { destination(shelf) } label: {
                            KomgaCoverCell(title: shelf.name, subtitle: nil, cover: cover(shelf.id))
                        }
                        .buttonStyle(.plain)
                        .onAppear {
                            if shelf.id == pager.items.last?.id { Task { await pager.loadNext() } }
                        }
                    }
                }
                .padding(StoryArcSpace.gutter)
            }
        }
        .background(theme.palette.surfaceCanvas)
        .navigationTitle(Text(kind == .readLists ? "komga.readLists" : "komga.collections", bundle: .module))
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .task {
            if lists == nil { lists = makePager() }
            if let lists, !lists.hasLoaded { await lists.loadNext() }
        }
        .refreshable { await lists?.reload() }
    }

    private func makePager() -> KomgaPager<KomgaShelf> {
        switch kind {
        case .readLists:
            KomgaPager { [client] in
                try await client.readLists(page: $0).map { KomgaShelf(id: $0.id, name: $0.name) }
            }
        case .collections:
            KomgaPager { [client] in
                try await client.collections(page: $0).map { KomgaShelf(id: $0.id, name: $0.name) }
            }
        }
    }

    private func cover(_ id: String) -> @Sendable () async throws -> Data {
        switch kind {
        case .readLists: { [client] in try await client.readListCover(id: id) }
        case .collections: { [client] in try await client.collectionCover(id: id) }
        }
    }

    @ViewBuilder
    private func destination(_ shelf: KomgaShelf) -> some View {
        switch kind {
        case .readLists:
            KomgaBookList(
                title: shelf.name, seriesName: nil, client: client, source: source, address: address,
                store: store, progress: progress, onOpen: onOpen,
                fetch: { [client] in try await client.readListBooks(id: shelf.id, page: $0) }
            )
        case .collections:
            KomgaSeriesList(
                title: shelf.name, client: client, source: source, address: address, store: store,
                progress: progress, onOpen: onOpen, isShelf: true,
                fetch: { [client] in try await client.collectionSeries(id: shelf.id, page: $0) }
            )
        }
    }
}

/// What a read list and a collection share on a cover grid: an id and a name.
struct KomgaShelf: Decodable, Sendable, Identifiable, Equatable {
    let id: String
    let name: String
}
