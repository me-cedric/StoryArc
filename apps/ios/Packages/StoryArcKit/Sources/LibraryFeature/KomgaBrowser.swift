public import SwiftUI

internal import DesignSystem
public import Komga
public import Persistence
public import StoryArcCore

/// A Komga server's libraries, and inside them series, books, read lists and collections.
///
/// `komga-server` mirrors the server's own structure rather than flattening it, so this is
/// screens in a stack: libraries, series, books. Android's `KomgaBrowserScreen` is the twin.
public struct KomgaBrowserView: View {
    @Environment(\.theme) private var theme

    private let source: Source
    private let address: KomgaAddress
    private let progress: ProgressStore?
    private let store: KomgaProgressStore
    private let onOpen: (Publication, URL) -> Void

    /// Owned, so a re-evaluated destination does not make a new client and reset the screen.
    @State private var client: KomgaClient
    @State private var libraries: [KomgaLibrary] = []
    @State private var failure: String?
    @State private var isLoading = true

    public init(
        source: Source,
        address: KomgaAddress,
        store: KomgaProgressStore,
        progress: ProgressStore? = nil,
        onOpen: @escaping (Publication, URL) -> Void = { _, _ in }
    ) {
        self.source = source
        self.address = address
        self.store = store
        self.progress = progress
        self.onOpen = onOpen
        _client = State(initialValue: KomgaClient(address: address))
    }

    public var body: some View {
        List {
            if let failure {
                Text(failure)
                    .textRole(.footnote)
                    .foregroundStyle(theme.palette.textPrimary)
            }
            if isLoading, failure == nil {
                ForEach(0 ..< 4, id: \.self) { _ in
                    RoundedRectangle(cornerRadius: StoryArcRadius.sm)
                        .fill(theme.palette.surfaceRaised)
                        .frame(width: 160, height: 16)
                        .accessibilityHidden(true)
                }
            }
            if !libraries.isEmpty {
                Section {
                    ForEach(libraries) { library in
                        if library.unavailable {
                            LabeledContent(library.name) {
                                Text("komga.library.unavailable", bundle: .module)
                            }
                            .foregroundStyle(theme.palette.textSecondary)
                        } else {
                            NavigationLink {
                                KomgaSeriesList(
                                    title: library.name, client: client, source: source, address: address,
                                    store: store, progress: progress, onOpen: onOpen,
                                    fetch: { [client] in try await client.series(libraryId: library.id, page: $0) }
                                )
                            } label: {
                                Text(library.name)
                            }
                        }
                    }
                } header: {
                    Text("komga.libraries", bundle: .module)
                }
            }
            if failure == nil, !isLoading {
                Section {
                    NavigationLink { KomgaShelfList(kind: .readLists, client: client, source: source,
                                                    address: address, store: store, progress: progress,
                                                    onOpen: onOpen) } label: {
                        Text("komga.readLists", bundle: .module)
                    }
                    NavigationLink { KomgaShelfList(kind: .collections, client: client, source: source,
                                                    address: address, store: store, progress: progress,
                                                    onOpen: onOpen) } label: {
                        Text("komga.collections", bundle: .module)
                    }
                }
            }
        }
        .navigationTitle(source.displayName)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .task {
            guard libraries.isEmpty, failure == nil else { return }
            do {
                libraries = try await client.libraries()
                // Reaching the server is the "next successful connection" a held write waits for.
                await KomgaSync.flush(source.id.uuidString, to: address, in: store, progress: progress)
            } catch {
                failure = KomgaMessage.of(error, source: source.displayName)
            }
            isLoading = false
        }
    }
}

/// A paged list of series as covers: a library's, or a collection's.
struct KomgaSeriesList: View {
    @Environment(\.theme) private var theme

    let title: String
    let client: KomgaClient
    let source: Source
    let address: KomgaAddress
    let store: KomgaProgressStore
    let progress: ProgressStore?
    let onOpen: (Publication, URL) -> Void
    /// Where an unsupported route is said at this screen. See ``KomgaMessage/ofLists(_:source:)``.
    var isShelf = false

    @State private var pager: KomgaPager<KomgaSeries>

    private let columns = [GridItem(.adaptive(minimum: 120), spacing: StoryArcSpace.md)]

    init(
        title: String, client: KomgaClient, source: Source, address: KomgaAddress,
        store: KomgaProgressStore, progress: ProgressStore?, onOpen: @escaping (Publication, URL) -> Void,
        isShelf: Bool = false,
        fetch: @escaping @Sendable (Int) async throws -> KomgaPage<KomgaSeries>
    ) {
        self.title = title
        self.client = client
        self.source = source
        self.address = address
        self.store = store
        self.progress = progress
        self.onOpen = onOpen
        self.isShelf = isShelf
        _pager = State(initialValue: KomgaPager(fetch: fetch))
    }

    var body: some View {
        ScrollView {
            if let failure = pager.failure {
                Text(isShelf ? KomgaMessage.ofLists(failure, source: source.displayName)
                             : KomgaMessage.of(failure, source: source.displayName))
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
                if !pager.hasLoaded, pager.failure == nil {
                    ForEach(0 ..< 10, id: \.self) { _ in KavitaSeriesCellPlaceholder() }
                }
                ForEach(pager.items) { series in
                    NavigationLink {
                        KomgaSeriesDetail(
                            series: series, client: client, source: source, address: address,
                            store: store, progress: progress, onOpen: onOpen
                        )
                    } label: {
                        KomgaCoverCell(
                            title: series.title,
                            subtitle: String(
                                format: String(localized: "komga.series.read %lld %lld",
                                               bundle: .module.inChosenLanguage, locale: .storyArc),
                                series.booksReadCount, series.booksCount
                            ),
                            fraction: series.booksCount > 0 && series.booksReadCount > 0
                                ? Double(series.booksReadCount) / Double(series.booksCount) : nil,
                            cover: { [client] in try await client.seriesCover(id: series.id) }
                        )
                    }
                    .buttonStyle(.plain)
                    // The next page, when the reader reaches the end of this one.
                    .onAppear {
                        if series.id == pager.items.last?.id { Task { await pager.loadNext() } }
                    }
                }
            }
            .padding(StoryArcSpace.gutter)
        }
        .background(theme.palette.surfaceCanvas)
        .navigationTitle(title)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .task { if !pager.hasLoaded { await pager.loadNext() } }
        // Tried again by pulling, which is also how a grey screen is brought back.
        .refreshable { await pager.reload() }
    }
}

/// A cover with a title and a line under it, loaded through the client because Komga's image
/// routes want the credential in a header, which an image loader has no way to send.
struct KomgaCoverCell: View {
    @Environment(\.theme) private var theme
    @Environment(\.displayScale) private var displayScale

    let title: String
    let subtitle: String?
    var fraction: Double?
    let cover: @Sendable () async throws -> Data

    @State private var image: Image?

    var body: some View {
        VStack(alignment: .leading, spacing: StoryArcSpace.xs) {
            ZStack {
                RoundedRectangle(cornerRadius: StoryArcRadius.md).fill(theme.palette.surfaceRaised)
                if let image {
                    image.resizable().scaledToFill().clipShape(RoundedRectangle(cornerRadius: StoryArcRadius.md))
                } else {
                    Text(title)
                        .textRole(.caption)
                        .foregroundStyle(theme.palette.textSecondary)
                        .multilineTextAlignment(.center)
                        .padding(StoryArcSpace.sm)
                }
            }
            .aspectRatio(2.0 / 3.0, contentMode: .fit)
            .clipped()

            Text(title).textRole(.body).foregroundStyle(theme.palette.textPrimary).lineLimit(2)
            if let subtitle {
                Text(subtitle).textRole(.caption).foregroundStyle(theme.palette.textSecondary).lineLimit(1)
            }
            if let fraction { ProgressView(value: fraction) }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(subtitle.map { "\(title), \($0)" } ?? title)
        .task {
            guard image == nil, let data = try? await cover() else { return }
            image = await RemoteCover.image(from: data, maxPixelSize: Int(360 * displayScale))
        }
    }
}
