public import SwiftUI

public import Audiobookshelf
internal import DesignSystem
public import Persistence
public import StoryArcCore

/// An Audiobookshelf server's book libraries, the books in one, and one book's page.
///
/// Screens in a stack, as the server structures them: libraries, books, a book. Android's
/// `AudiobookshelfBrowserScreen` is the twin.
public struct AudiobookshelfBrowserView: View {
    @Environment(\.theme) private var theme

    private let source: Source
    private let account: AudiobookshelfAccount
    private let onOpen: (Publication, URL) -> Void

    @State private var client = AudiobookshelfClient(pins: .app)
    @State private var libraries: [AbsLibrary] = []
    @State private var failure: String?
    @State private var isLoading = true

    public init(
        source: Source, account: AudiobookshelfAccount, onOpen: @escaping (Publication, URL) -> Void = { _, _ in }
    ) {
        self.source = source
        self.account = account
        self.onOpen = onOpen
    }

    public var body: some View {
        List {
            if let failure {
                Text(failure).textRole(.footnote).foregroundStyle(theme.palette.textPrimary)
            }
            if isLoading, failure == nil {
                ForEach(0 ..< 4, id: \.self) { _ in
                    RoundedRectangle(cornerRadius: StoryArcRadius.sm)
                        .fill(theme.palette.surfaceRaised)
                        .frame(width: 160, height: 16)
                        .accessibilityHidden(true)
                }
            }
            if !isLoading, failure == nil, libraries.isEmpty {
                Text("audiobookshelf.libraries.empty", bundle: .module)
                    .textRole(.footnote).foregroundStyle(theme.palette.textSecondary)
            }
            if !libraries.isEmpty {
                Section {
                    ForEach(libraries, id: \.id) { library in
                        NavigationLink {
                            AudiobookshelfBookList(
                                library: library, client: client, source: source, account: account, onOpen: onOpen)
                        } label: {
                            Text(library.name)
                        }
                    }
                } header: {
                    Text("komga.libraries", bundle: .module)
                }
            }
        }
        .navigationTitle(source.displayName)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .task {
            guard libraries.isEmpty, failure == nil else { return }
            do { libraries = try await client.libraries(account) } catch {
                failure = AudiobookshelfMessage.of(error, source: source.displayName)
            }
            isLoading = false
        }
    }
}

/// What a failed request says, in the reader's words. An unreachable server is a quiet sentence.
enum AudiobookshelfMessage {
    static func of(_ error: any Error, source: String) -> String {
        if case AbsError.refused = error {
            return String(
                format: String(localized: "source.unauthorized.refused.body %@",
                               bundle: .module.inChosenLanguage, locale: .storyArc), source)
        }
        return String(
            format: String(localized: "source.offline.body %@", bundle: .module.inChosenLanguage, locale: .storyArc),
            source)
    }
}

/// The books of one library, a page at a time.
struct AudiobookshelfBookList: View {
    @Environment(\.theme) private var theme

    let library: AbsLibrary
    let client: AudiobookshelfClient
    let source: Source
    let account: AudiobookshelfAccount
    let onOpen: (Publication, URL) -> Void

    @State private var items: [AbsItem] = []
    @State private var total = 0
    @State private var failure: String?
    @State private var loaded = false
    @State private var isLoadingPage = false

    private let columns = [GridItem(.adaptive(minimum: 120), spacing: StoryArcSpace.md)]

    var body: some View {
        ScrollView {
            if let failure {
                Text(failure).textRole(.footnote).foregroundStyle(theme.palette.textPrimary)
                    .padding(StoryArcSpace.gutter)
            } else if loaded, items.isEmpty {
                Text("kavita.empty", bundle: .module).textRole(.footnote)
                    .foregroundStyle(theme.palette.textSecondary).padding(StoryArcSpace.gutter)
            }
            LazyVGrid(columns: columns, spacing: StoryArcSpace.md) {
                ForEach(items, id: \.id) { item in
                    NavigationLink {
                        AudiobookshelfBookDetail(
                            item: item, client: client, source: source, account: account, onOpen: onOpen)
                    } label: {
                        KomgaCoverCell(
                            title: item.title, subtitle: item.author,
                            cover: { [client, account] in try await client.cover(account, id: item.id) })
                    }
                    .buttonStyle(.plain)
                    .onAppear { if item.id == items.last?.id { Task { await loadNext() } } }
                }
            }
            .padding(StoryArcSpace.gutter)
        }
        .background(theme.palette.surfaceCanvas)
        .navigationTitle(library.name)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .task { if !loaded { await loadNext() } }
        .refreshable {
            items = []
            total = 0
            failure = nil
            loaded = false
            await loadNext()
        }
    }

    private func loadNext() async {
        guard !isLoadingPage, !loaded || items.count < total else { return }
        isLoadingPage = true
        defer { isLoadingPage = false }
        do {
            let page = try await client.items(account, library: library.id, page: items.count / 50)
            items += page.results
            total = page.total
            failure = nil
        } catch {
            failure = AudiobookshelfMessage.of(error, source: source.displayName)
        }
        loaded = true
    }
}

/// One book: who wrote and read it, how long it is, and the one action, listening.
struct AudiobookshelfBookDetail: View {
    @Environment(\.theme) private var theme

    let item: AbsItem
    let client: AudiobookshelfClient
    let source: Source
    let account: AudiobookshelfAccount
    let onOpen: (Publication, URL) -> Void

    @State private var expanded: AbsItem?
    @State private var failure: String?
    @State private var isFetching = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: StoryArcSpace.md) {
                Text(item.title).textRole(.title1).foregroundStyle(theme.palette.textPrimary)
                if let author = item.author {
                    Text(author).textRole(.headline).foregroundStyle(theme.palette.textSecondary)
                }
                if let narrator = (expanded ?? item).narrator {
                    Text("audiobookshelf.narrator \(narrator)", bundle: .module)
                        .textRole(.subheadline).foregroundStyle(theme.palette.textSecondary)
                }
                if let duration = (expanded ?? item).media.duration {
                    Text(Duration.seconds(duration).formatted(.units(allowed: [.hours, .minutes], width: .abbreviated)))
                        .textRole(.subheadline).foregroundStyle(theme.palette.textSecondary)
                }
                if isFetching {
                    Label {
                        Text("catalogue.connecting", bundle: .module)
                    } icon: {
                        ProgressView()
                    }
                    .textRole(.subheadline).foregroundStyle(theme.palette.textSecondary)
                } else {
                    Button { Task { await listen() } } label: {
                        Text("audiobookshelf.listen", bundle: .module)
                            .frame(maxWidth: .infinity).padding(.vertical, StoryArcSpace.xs)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(theme.accent)
                }
                if let failure {
                    Text(failure).textRole(.footnote).foregroundStyle(theme.palette.textPrimary)
                }
            }
            .padding(StoryArcSpace.gutter)
        }
        .background(theme.palette.surfaceCanvas)
        .navigationTitle(item.title)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .task { expanded = try? await client.item(account, id: item.id) }
    }

    private func listen() async {
        isFetching = true
        failure = nil
        defer { isFetching = false }
        // The list gives no files: the expanded item does.
        let full: AbsItem
        do {
            if let expanded { full = expanded } else { full = try await client.item(account, id: item.id) }
        } catch {
            failure = AudiobookshelfMessage.of(error, source: source.displayName)
            return
        }
        let opening = AudiobookshelfOpening(account: account, sourceID: source.id)
        let result = await opening.fetch(full)
        if case let .opened(publication, url) = result {
            onOpen(publication, url)
        } else {
            failure = result.reason(server: source.displayName)
        }
    }
}
