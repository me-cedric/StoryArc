public import SwiftUI

internal import DesignSystem
internal import Persistence
public import StoryArcCore

/// Collections and reading lists, in one place.
///
/// `collections-and-reading-lists` requires local and server groupings to appear "in one
/// list, each labelled with its source" rather than segregated. Two sections here because
/// they are two different ideas, not two different origins — the origin is a label on a row.
///
/// Drawn as two shelves of covers rather than two lists of names. §3.6 of the revamp: "a
/// collection with no artwork is a folder listing", and a folder listing is the one thing
/// this app is not. Each section leads with the sentence that says what its shelves *are*,
/// because *collection* and *reading list* are words a reader has to be taught once.
public struct ShelvesView: View {
    @Environment(\.theme) private var theme

    private let model: LibraryModel
    private let onOpen: (Publication, URL) -> Void

    @State private var creating: ShelfDraft?
    @State private var draftName = ""
    @State private var renaming: ShelfRenameTarget? // Task 7.10

    /// Set when a server would not take the shelf the reader asked it to keep.
    @State private var serverRefusedTheShelf = false

    /// Which shelves the reader has asked to see on the home surface.
    ///
    /// `@AppStorage` of one scalar, the way availability and the download filter are stored
    /// — see ``PinnedShelves/stored``. Not on ``LibraryModel``, and not in `ShelvesStore`:
    /// `home-screen` requires unpinning to leave "the collection or the list" untouched, and
    /// a pin that lived in the same record as the shelf would be one careless `map` away
    /// from breaking that.
    /// Internal rather than private: ``ShelfRowActions`` writes it, and an extension in
    /// another file cannot see a private stored property.
    @AppStorage(PinnedShelves.storageKey) var pinnedShelves = ""

    /// What each server answers, kept so the home surface can name it — ``RememberedShelf``.
    @AppStorage(RememberedShelf.storageKey) var rememberedShelves = ""

    /// Every Kavita server's own collections and reading lists, once asked for.
    ///
    /// Fetched here rather than per row: the spec wants a server's collections "alongside
    /// local ones", which means inside the same two sections, and a section cannot be built
    /// from rows that each fetch their own.
    @State private var serverShelves: [ServerShelf] = []

    /// Which of those servers could take a new shelf, per kind.
    ///
    /// `collections-and-reading-lists` offers a server at creation only when it "supports"
    /// the kind being made, and a server that has just answered is the only honest reading of
    /// that — an empty answer and no answer are different things.
    @State private var capable = ServerShelves(shelves: [], listCapable: [])

    /// Edits owed to a server, so a shelf can say so and a conflict can be said once.
    ///
    /// Read into the view rather than asked for per card: the badge and the notice come out
    /// of the same reconciliation, and a card that fetched its own would disagree with the
    /// alert above it.
    @State private var edits = ShelfEditQueue()

    /// The shelf a reader has asked to delete and not yet answered for.
    ///
    /// `collections-and-reading-lists`: deleting a collection is confirmed, and the
    /// confirmation "states plainly that the publications themselves are not deleted". This
    /// is the gap between the two — while it holds something, nothing has been written.
    @State private var deleting: ShelfDeletion?
    @State private var deletingServerShelf: ServerShelfDeletion? // task 12.6: `deleting` for a server shelf

    public init(model: LibraryModel, onOpen: @escaping (Publication, URL) -> Void = { _, _ in }) {
        self.model = model
        self.onOpen = onOpen
    }

    /// The shelf lattice.
    ///
    /// Adaptive rather than a column count, for the reason ``CoverGrid`` gives: a fixed
    /// count gives a phone postage stamps and an iPad a wall. The minimum is wider than a
    /// publication's because a shelf is a composite of four covers, and four covers below
    /// about 150 pt stop being four covers.
    private var columns: [GridItem] {
        [GridItem(.adaptive(minimum: 150, maximum: 220), spacing: StoryArcSpace.lg, alignment: .top)]
    }

    public var body: some View {
        let shelves = model.shelves
        let serverCollections = serverShelves.filter { !$0.isList }
        let serverLists = serverShelves.filter(\.isList)

        ScrollView {
            LazyVStack(alignment: .leading, spacing: StoryArcSpace.xxl) {
                collections(shelves.collections, server: serverCollections).id(ShelvesFocus.collections.sectionID)
                lists(shelves.lists, server: serverLists).id(ShelvesFocus.lists.sectionID)
            }.scrollTargetLayout()
            .padding(.horizontal, StoryArcSpace.gutter)
            .padding(.vertical, StoryArcSpace.lg)
        }
        .background(theme.palette.surfaceCanvas).modifier(ShelvesFocusScroll())
        .task {
            if serverShelves.isEmpty {
                capable = await ServerShelf.fetch(
                    in: model.registry,
                    credentials: CredentialStore()
                )
                serverShelves = capable.shelves
                // Kept, because the home surface may not ask a server anything — and left
                // alone when none answered. See ``ServerShelves/record(keeping:)``.
                rememberedShelves = capable.record(keeping: rememberedShelves) ?? rememberedShelves
            }
            // Outside the guard: what is owed, and what is still to be said about a conflict,
            // are worth reading every time this screen appears, not only the first.
            await reconcile()
        }
        .navigationTitle(Text("shelves.title", bundle: .module)).libraryShelvesPicker()
        .toolbar { ToolbarItem(placement: .primaryAction) { newMenu } }
        // `collections-and-reading-lists`: a new shelf is kept on this device by default "or
        // on a server if the user chooses one", and "the storage location is stated at
        // creation, not discovered later". ``ShelfCreation`` asks both.
        .shelfCreation($creating, name: $draftName) { kind, name in
            switch kind {
            case .collection: model.create(collection: name)
            case .list: model.create(list: name)
            }
        } onServer: { kind, name, page in
            Task { await keep(kind, named: name, on: page) }
        }
        .shelfRename($renaming) { model.rename($0) }
        // A server that would not take it is said out loud rather than quietly turned into a
        // local shelf: a shelf whose stated home is a lie is worse than an error.
        .alert(
            Text("shelves.new.refused", bundle: .module),
            isPresented: $serverRefusedTheShelf
        ) {
            Button {} label: { Text("shelves.conflict.understood", bundle: .module) }
        }
        // `collections-and-reading-lists`: on a conflict "the user is told once what
        // changed". Dismissing it is what makes it once — the notice is deleted, not
        // hidden, so the next refresh has nothing left to raise.
        .alert(
            Text("shelves.conflict.title", bundle: .module),
            isPresented: Binding(get: { edits.nextNotice != nil }, set: { _ in }),
            presenting: edits.nextNotice
        ) { notice in
            Button {
                let store = ShelfEditStore()
                store.update { $0.acknowledging(notice.id) }
                edits = store.queue()
            } label: {
                Text("shelves.conflict.understood", bundle: .module)
            }
        } message: { notice in
            // Task 7.4: an order has no entries to name, only the order itself.
            if notice.isOrder {
                Text("shelves.conflict.body.order \(notice.shelfName)", bundle: .module)
            } else {
                Text(
                    "shelves.conflict.body \(notice.shelfName) \(notice.discarded.joined(separator: ", "))",
                    bundle: .module
                )
            }
        }
        .shelfDeletionConfirmation($deleting, model: model)
        .serverShelfDeletionConfirmation($deletingServerShelf, removingFrom: $serverShelves)
    }

    // MARK: Sections

    @ViewBuilder
    private func collections(
        _ local: [PublicationCollection],
        server: [ServerShelf]
    ) -> some View {
        VStack(alignment: .leading, spacing: StoryArcSpace.md) {
            heading("shelves.collections", about: "shelves.collections.about")

            if local.isEmpty && server.isEmpty {
                makeShelfButton("shelves.new.collection") {
                    draftName = ""
                    creating = draft(.collection)
                }
            }

            if !local.isEmpty || !server.isEmpty {
                LazyVGrid(columns: columns, alignment: .leading, spacing: StoryArcSpace.xl) {
                    ForEach(local) { collection in
                        NavigationLink {
                            CollectionDetail(model: model, id: collection.id)
                        } label: {
                            // `collections-and-reading-lists` gives a collection with
                            // contents a cover "composite of its first four member covers",
                            // and the artwork is the interface.
                            ShelfCard(
                                model: model,
                                title: collection.name,
                                subtitle: subtitle(count: collection.members.count, origin: collection.origin),
                                tiles: CompositeCover.tiles(of: collection)
                            )
                        }
                        .buttonStyle(.plain)
                        .contextMenu {
                            pinButton(.collection(collection.id), in: $pinnedShelves)
                            renameButton { renaming = ShelfRenameTarget(collection) }
                            deleteButton { deleting = ShelfDeletion(collection) }
                        }
                    }
                    ForEach(server) { shelf in
                        serverShelfCell(shelf, model: model, deleting: $deletingServerShelf, pinned: $pinnedShelves) {
                            KavitaCollectionView(
                                server: shelf.server,
                                collectionID: shelf.id,
                                title: shelf.title,
                                model: model,
                                onOpen: onOpen
                            )
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func lists(_ local: [ReadingList], server: [ServerShelf]) -> some View {
        let finished = model.finishedPublications

        VStack(alignment: .leading, spacing: StoryArcSpace.md) {
            heading("shelves.lists", about: "shelves.lists.about")

            if local.isEmpty && server.isEmpty {
                makeShelfButton("shelves.new.list") {
                    draftName = ""
                    creating = draft(.list)
                }
            }

            if !local.isEmpty || !server.isEmpty {
                LazyVGrid(columns: columns, alignment: .leading, spacing: StoryArcSpace.xl) {
                    ForEach(local) { list in
                        NavigationLink {
                            ReadingListDetail(model: model, id: list.id)
                        } label: {
                            // A list's tiles are its first four entries in *its* order, and
                            // its rail is how far through that order the reader is — the
                            // two things that make it a list rather than a bag.
                            ShelfCard(
                                model: model,
                                title: list.name,
                                subtitle: subtitle(count: list.entries.count, origin: list.origin),
                                tiles: ShelfCover.tiles(of: list),
                                progress: ShelfProgress(
                                    done: list.position { finished.contains($0) },
                                    total: list.entries.count
                                )
                            )
                        }
                        .buttonStyle(.plain)
                        .contextMenu {
                            pinButton(.list(list.id), in: $pinnedShelves)
                            renameButton { renaming = ShelfRenameTarget(list) }
                            deleteButton { deleting = ShelfDeletion(list) }
                        }
                    }
                    ForEach(server) { serverListCell($0) }
                }
            }
        }
    }

    /// One server reading list's cell, lifted out so `lists(_:server:)` stays inside the
    /// fifty-line function body the linter allows. Its menu is `serverShelfCell`'s.
    @ViewBuilder
    private func serverListCell(_ shelf: ServerShelf) -> some View {
        serverShelfCell(
            shelf,
            pending: edits.pending(for: ShelfSync.key(shelf)).count,
            model: model,
            deleting: $deletingServerShelf,
            pinned: $pinnedShelves
        ) {
            KavitaListView(
                server: shelf.server,
                listID: shelf.id,
                title: shelf.title,
                progress: model.progressStore,
                onOpen: onOpen
            )
        }
    }

    // MARK: Pieces

    /// A section's name and the one sentence that says what its shelves are.
    ///
    /// §3.6 asks for Komga's metaphor in the copy — a collection groups what you like, a
    /// reading list is a playlist for books. Above the shelf rather than only in the empty
    /// state, because the reader who has never met the word is not always the reader who
    /// has none of them — and it *is* the empty state, because a second sentence saying
    /// there are none of something the line above has just defined tells the reader nothing
    /// the blank space below it does not.
    @ViewBuilder
    private func heading(_ title: LocalizedStringKey, about: LocalizedStringKey) -> some View {
        VStack(alignment: .leading, spacing: StoryArcSpace.hair) {
            Text(title, bundle: .module)
                .textRole(.title3)
                .foregroundStyle(theme.palette.textPrimary)
            Text(about, bundle: .module)
                .textRole(.footnote)
                .foregroundStyle(theme.palette.textSecondary)
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }

    /// What an empty section offers instead of blank space.
    ///
    /// The sentence stays where ``heading(_:about:)`` puts it — repeating "no collections
    /// yet" under a line that has just explained what a collection is tells the reader
    /// nothing the blank space does not. What the blank space *was* missing is the way out:
    /// the only way to make a shelf was the `+` in the navigation bar, which is a control a
    /// reader has to already know about on the one screen where they demonstrably do not.
    @ViewBuilder
    private func makeShelfButton(
        _ title: LocalizedStringKey,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            Label {
                Text(title, bundle: .module)
            } icon: {
                Image(systemName: "plus")
            }
        }
        .buttonStyle(.bordered)
        .padding(.top, StoryArcSpace.xs)
    }

    @ViewBuilder
    private var newMenu: some View {
        Menu {
            Button {
                draftName = ""
                creating = draft(.collection)
            } label: {
                Text("shelves.new.collection", bundle: .module)
            }
            Button {
                draftName = ""
                creating = draft(.list)
            } label: {
                Text("shelves.new.list", bundle: .module)
            }
        } label: {
            Label {
                Text("shelves.new", bundle: .module)
            } icon: {
                Image(systemName: "plus")
            }
        }
    }

    /// What the reader is making, and where it could go.
    private func draft(_ kind: ShelfDraft.Kind) -> ShelfDraft {
        ShelfDraft(kind, from: capable)
    }

    /// Makes the shelf on the server the reader chose, and shows it beside the local ones.
    private func keep(_ kind: ShelfDraft.Kind, named name: String, on page: KavitaPage) async {
        guard let made = await ShelfCreation.make(kind, named: name, on: page) else {
            serverRefusedTheShelf = true
            return
        }
        serverShelves.append(made)
    }

    /// Asks every server shelf what it holds, settles what has landed, and pushes what has
    /// not — the "on reconnection" half of the offline rule, driven by the one moment this
    /// screen already knows a server answered. Collections are asked too, and this is the one
    /// screen that can ask: it alone holds every shelf of every server at once, and what it
    /// writes down is what a pinned collection draws from on a home surface that may not ask.
    private func reconcile() async {
        let store = ShelfEditStore()
        await ShelfSync.reconcile(
            shelves: serverShelves,
            store: store,
            progress: KavitaProgressStore()
        )
        edits = store.queue()
    }

    /// The count, and where the grouping came from.
    private func subtitle(count: Int, origin: ShelfOrigin) -> String {
        shelfSubtitle(
            count: count,
            sourceName: origin.sourceID.flatMap { model.registry[$0]?.displayName }
        )
    }
}
