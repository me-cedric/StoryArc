public import SwiftUI

internal import DesignSystem
internal import Komga
public import Persistence
public import StoryArcCore

/// One series: its summary, the Continue action, and its books in the server's number order.
struct KomgaSeriesDetail: View {
    @Environment(\.theme) private var theme

    let series: KomgaSeries
    let client: KomgaClient
    let source: Source
    let address: KomgaAddress
    let store: KomgaProgressStore
    let progress: ProgressStore?
    let onOpen: (Publication, URL) -> Void

    var body: some View {
        KomgaBookList(
            title: series.title, seriesName: series.title, summary: series.metadata.summary, client: client,
            source: source, address: address, store: store, progress: progress, onOpen: onOpen,
            fetch: { [client] in try await client.books(seriesId: series.id, page: $0) }
        )
    }
}

/// A paged list of books, with Continue above it when it is a series. Used for a series and for
/// a read list, which differ only in what they ask the server for.
struct KomgaBookList: View {
    @Environment(\.theme) private var theme

    let title: String
    /// What a download is filed under when the book does not name its own series.
    let seriesName: String?
    var summary: String = ""
    let client: KomgaClient
    let source: Source
    let address: KomgaAddress
    let store: KomgaProgressStore
    let progress: ProgressStore?
    let onOpen: (Publication, URL) -> Void

    @State private var pager: KomgaPager<KomgaBook>
    @State private var fetching: String?
    @State private var notice: String?
    /// What the reader marked here, until the next listing says the same.
    @State private var marked: [String: KomgaBooks.ReadState] = [:]
    @State private var kept: Set<String> = []

    init(
        title: String, seriesName: String?, summary: String = "", client: KomgaClient, source: Source,
        address: KomgaAddress, store: KomgaProgressStore, progress: ProgressStore?,
        onOpen: @escaping (Publication, URL) -> Void,
        fetch: @escaping @Sendable (Int) async throws -> KomgaPage<KomgaBook>
    ) {
        self.title = title
        self.seriesName = seriesName
        self.summary = summary
        self.client = client
        self.source = source
        self.address = address
        self.store = store
        self.progress = progress
        self.onOpen = onOpen
        _pager = State(initialValue: KomgaPager(fetch: fetch))
    }

    private func state(_ book: KomgaBook) -> KomgaBooks.ReadState { marked[book.id] ?? KomgaBooks.state(of: book) }

    private var target: KomgaBook? {
        KomgaBooks.continueTarget(in: pager.items.filter { state($0) != .read })
    }

    var body: some View {
        List {
            if !summary.isEmpty {
                Text(summary).textRole(.footnote).foregroundStyle(theme.palette.textSecondary)
            }
            if seriesName != nil, let target {
                Button { Task { await open(target) } } label: {
                    Text("kavita.continue \(target.title)", bundle: .module)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, StoryArcSpace.xs)
                }
                .buttonStyle(.glassProminent)
                .tint(theme.accent)
                .disabled(fetching != nil)
            }
            if let failure = pager.failure {
                Text(KomgaMessage.ofLists(failure, source: source.displayName))
                    .textRole(.footnote)
                    .foregroundStyle(theme.palette.textPrimary)
            }
            if let notice {
                Text(notice).textRole(.footnote).foregroundStyle(theme.palette.textPrimary)
            }
            ForEach(pager.items) { book in
                row(book)
                    .onAppear {
                        if book.id == pager.items.last?.id { Task { await pager.loadNext() } }
                    }
            }
            if pager.hasLoaded, pager.items.isEmpty, pager.failure == nil {
                Text("kavita.empty", bundle: .module).foregroundStyle(theme.palette.textSecondary)
            }
        }
        .navigationTitle(title)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .task {
            guard !pager.hasLoaded else { return }
            await load()
        }
        .refreshable {
            await pager.reload()
            await pull()
        }
    }

    private func row(_ book: KomgaBook) -> some View {
        Button { Task { await open(book) } } label: {
            HStack(spacing: StoryArcSpace.sm) {
                VStack(alignment: .leading, spacing: StoryArcSpace.xs) {
                    Text(book.title).foregroundStyle(theme.palette.textPrimary)
                    Text(detail(book)).textRole(.caption).foregroundStyle(theme.palette.textSecondary)
                }
                Spacer(minLength: 0)
                if fetching == book.id {
                    ProgressView()
                } else if state(book) == .read {
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(StoryArcColor.Status.success)
                } else if kept.contains(book.id) {
                    Image(systemName: "arrow.down.circle.fill").foregroundStyle(theme.palette.textSecondary)
                }
            }
        }
        .buttonStyle(.plain)
        .disabled(fetching != nil || !book.isServable)
        .contextMenu {
            Button { Task { await keep(book) } } label: {
                Label { Text("kavita.keep", bundle: .module) } icon: { Image(systemName: "arrow.down.circle") }
            }
            .disabled(!book.isServable)
            Button { Task { await mark(book, read: true) } } label: {
                Label { Text("komga.markRead", bundle: .module) } icon: { Image(systemName: "checkmark.circle") }
            }
            Button { Task { await mark(book, read: false) } } label: {
                Label { Text("komga.markUnread", bundle: .module) } icon: { Image(systemName: "circle") }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(book.title), \(detail(book))")
        .accessibilityAddTraits(.isButton)
    }

    private func detail(_ book: KomgaBook) -> String {
        guard book.isServable else {
            return String(localized: "komga.book.unservable", bundle: .module.inChosenLanguage, locale: .storyArc)
        }
        let pages = String(
            format: String(localized: "komga.book.pages %lld", bundle: .module.inChosenLanguage, locale: .storyArc),
            book.media.pagesCount
        )
        switch state(book) {
        case .unread: return pages
        case .read: return pages
        case let .inProgress(page):
            return String(
                format: String(localized: "komga.series.read %lld %lld",
                               bundle: .module.inChosenLanguage, locale: .storyArc),
                page, book.media.pagesCount
            )
        }
    }

    private func load() async {
        await pager.loadNext()
        await pull()
    }

    /// The pull on refresh: other devices' positions for the books of this listing.
    private func pull() async {
        guard let progress else { return }
        await KomgaSync.pull(
            pager.items, of: source.id.uuidString, to: address, in: store, into: progress
        )
        let queue = DownloadQueue.shared()
        kept = Set(pager.items.map(\.id).filter { queue.file(of: KomgaOpening.downloadID($0, on: source.id)) != nil })
    }

    private func open(_ book: KomgaBook) async {
        guard let result = await fetch(book) else { return }
        if case let .opened(publication, file) = result { onOpen(publication, file) }
    }

    private func keep(_ book: KomgaBook) async { _ = await fetch(book) }

    /// Fetches through the queue, saying why when it fails.
    private func fetch(_ book: KomgaBook) async -> KomgaOpening.Result? {
        guard fetching == nil else { return nil }
        fetching = book.id
        notice = nil
        defer { fetching = nil }
        let opening = KomgaOpening(address: address, sourceID: source.id, store: store, progress: progress)
        let result = await opening.fetch(book, series: seriesName ?? book.seriesTitle)
        notice = result.reason(server: source.displayName)
        if case .opened = result { kept.insert(book.id) }
        return result
    }

    /// A deliberate mark, sent now or held until the server answers.
    private func mark(_ book: KomgaBook, read: Bool) async {
        marked[book.id] = read ? .read : .unread
        let origin = KomgaOrigin(sourceId: source.id.uuidString, bookId: book.id, pages: book.media.pagesCount)
        await KomgaSync.report(
            KomgaUnsent(origin: origin, completed: read ? true : nil, unread: !read),
            to: address, in: store, progress: progress
        )
        guard let progress, let id = store.publication(forBook: book.id, on: source.id.uuidString),
              let held = try? await progress.progress(forStableID: id)
        else { return }
        try? await progress.mark(held.identity, finished: read)
    }
}
