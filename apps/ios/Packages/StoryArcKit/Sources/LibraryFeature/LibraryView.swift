public import SwiftUI

internal import DesignSystem
public import Persistence
internal import Catalogue
internal import UniformTypeIdentifiers
public import StoryArcCore

/// The library, on whichever of the shell's surfaces is asking for it.
///
/// One view for three of them, because they are one screen over three sets: the whole
/// shelf, the part of it this device can open with no network, and the same shelf
/// narrowed by what the reader typed. ``LibrarySurface`` is the only thing that differs,
/// and it differs in what is listed and what chrome is put on top — never in the cell,
/// the grid or the way in to a reader.
///
/// **This comment said a `NavigationSplitView` here "would be a second, disagreeing
/// navigation", and the Library destination is now composed as one.** The half that was
/// right is unchanged and is why the *shell* is still a `TabView` with `.sidebarAdaptable`:
/// the platform draws the tab bar on a phone and the sidebar on an iPad from the *same*
/// three destinations, and a split around those would be a second destination set to keep in
/// step. The half that was wrong conflated a destination set with a layout. A list and its
/// detail name no destinations at all, which is what lets the shelf have one without the
/// shell having two. ``LibraryView/container`` in `LibraryPanes.swift` carries the argument
/// and the two shapes it refuses.
public struct LibraryView: View {
    // The state below is internal rather than private because `content` and its empty
    // states live in `LibraryContent.swift`, and `private` does not reach across a file.
    // Internal, not public: nothing outside this module can see them.
    @Environment(\.theme) var theme
    /// `library-browsing`'s list fallback at an accessibility text size — see
    /// ``libraryFallsBackToList(stored:textSize:)``, read here rather than in
    /// ``CoverGrid`` because the choice of *which* layout to draw belongs with
    /// `shelfBody`, not with the grid that is only one of its two answers.
    @Environment(\.dynamicTypeSize) var textSize
    /// Which local picker is up, if either.
    ///
    /// One optional rather than the two booleans this replaced. Those declared a
    /// `fileImporter` each, both on the body below, and SwiftUI presents only the last such
    /// modifier applied — so *Add a folder* silently opened nothing. ``LocalPick`` and
    /// ``LocalPickerTests`` carry the rest of that story.
    @State var picking: LocalPick?
    /// Which source sheet is up, if any — see ``AddedSource``, which Home shares.
    @State var addingSource: AddedSource?

    /// What the shelf is narrowed to: everything, or only what opens with no network.
    ///
    /// `library-browsing` makes availability the library's primary axis and demands that the
    /// choice "persists until changed". `@AppStorage` rather than a field on `LibraryQuery`:
    /// the query is the value both platforms share and both encode, and this is one shelf
    /// choice that belongs to the iOS screen. It lands in the same `UserDefaults` the rest of
    /// the library's preferences use, under a key of its own, so nothing has to be migrated.
    @AppStorage(LibraryAvailability.storageKey)
    var availability: LibraryAvailability = .everywhere

    /// The download group of the filter, which is a facet rather than an axis.
    ///
    /// Beside ``availability`` and not inside it: ``DownloadFilter`` sets out why the two
    /// are different questions. Stored the same way, and for the same reason — the query is
    /// what both platforms encode, and `library-browsing` asks that a filter still be
    /// applied when the reader comes back.
    @AppStorage(DownloadFilter.storageKey)
    var downloads: DownloadFilter = .either

    /// Whether the shelf shows a series as one cell, or every issue as its own.
    ///
    /// `library-browsing` asks for the choice and asks it to persist across visits. Stored
    /// beside ``availability`` and ``downloads``, and for the same reason: the query is the
    /// value both platforms encode, and this is one iOS shelf choice with a `UserDefaults`
    /// key of its own. Global rather than per scope, unlike the layout — how a reader wants
    /// a series presented is a habit, not a property of a source.
    @AppStorage(LibraryGrouping.storageKey)
    var grouping: LibraryGrouping = .series

    /// What the search screen is narrowed to.
    ///
    /// The same type as ``availability`` under a **different key**, which is the whole point:
    /// they are the same question asked about two screens. A shared key would have narrowing a
    /// search on a train silently narrow the shelf the reader goes back to — a filter they
    /// never set, on a destination `navigation-shell` promises to return "with its scroll
    /// position and filters intact".
    ///
    /// `library-browsing` asks this choice to persist "until changed" in its own right, which
    /// is why it is stored rather than held in `@State`.
    @AppStorage(LibraryAvailability.searchScopeKey)
    var searchScope: LibraryAvailability = .everywhere

    /// The source being shown, and which of its two screens — see ``SourceDestination``.
    ///
    /// An identifier rather than the `Source`: a navigation destination needs something
    /// `Hashable`, and a source carries a connection state that changes while the reader is
    /// inside it — which would pop the screen they are reading.
    @State var browsing: SourceDestination?

    /// The term to hand a server's own search when one is opened from the library.
    @State var serverSearch = ""

    /// One search, put to the whole library at once.
    ///
    /// Held here rather than in the model because it is a question in progress rather than a
    /// fact about the library: leaving the search surface ends it, and the answers a server
    /// gave to a term nobody is typing any more are not worth keeping.
    @State var search = LibrarySearch()

    /// Which face of the library this is.
    let surface: LibrarySurface

    /// Owned by the app layer, not by this view.
    ///
    /// The app is what knows the reader was just dismissed, and a `.task` on this
    /// view does not fire again when a full-screen cover goes away — so the
    /// progress bars under the covers never updated. Whoever can observe the
    /// return has to be the one holding the model.
    let model: LibraryModel

    let onOpen: (Publication, URL) -> Void

    /// How a page opened from this surface starts an audiobook at a chosen chapter — see
    /// ``PublicationDetailView/onListen``. `nil` on a surface with no player behind it.
    let onListen: ((Publication, URL, Int) -> Void)?

    /// Whether a reader has a publication open — see the initialiser.
    let isReading: @MainActor () -> Bool

    /// Whether the app is in the foreground, for the second of the two retry occasions.
    @Environment(\.scenePhase) private var scenePhase
    let progress: ProgressStore?
    /// See the initialiser. Watched rather than read: only a *change* is a request.
    let showLibrary: Int
    /// See the initialiser. Watched rather than read, the same way ``showLibrary`` is.
    let openShelvesRequest: Int
    /// A source browser asked for from outside the Library tab.
    let browseRequest: LibraryBrowseRequest?

    /// One pin set for the whole app, loaded once.
    ///
    /// Shared between adding a catalogue and browsing one on purpose: a certificate the
    /// reader accepted while adding a server has to still be accepted when its covers load.
    /// ``SwiftUI/View/addingSources(to:pins:sheet:)`` is handed this one for that reason.
    @State var pins: CertificatePins
    let credentials = CredentialStore()
    let kavitaProgress = KavitaProgressStore()

    /// `onOpen` is how the app layer reaches the reader. The library knows which
    /// publication was chosen and where it lives; it does not know what a reader
    /// is.
    public init(
        model: LibraryModel,
        /// Which of the shell's surfaces this instance is drawing.
        surface: LibrarySurface = .shelf,
        progress: ProgressStore? = nil,
        onOpen: @escaping (Publication, URL) -> Void = { _, _ in },
        /// How a chosen chapter reaches the player. `audio-playback` requires a chapter
        /// chosen on the page to start "at that chapter rather than where the book was
        /// left", and the library knows neither what a player is nor where the audio is.
        onListen: ((Publication, URL, Int) -> Void)? = nil,
        /// How often the app layer has asked for the shelf itself.
        ///
        /// `navigation-shell` promises that returning to a destination is a return rather
        /// than a reset — but a quick action that names *the library* promises the shelf,
        /// not wherever the reader last was. Where this view has navigated to is `@State`,
        /// which nothing outside can reach, so the app layer changes a number and the view
        /// answers by unwinding itself.
        showLibrary: Int = 0,
        /// Whether a reader currently has a publication open.
        ///
        /// `sources`' automatic recovery must not "interrupt reading", and this view is where
        /// both retry mechanisms are started — so this is where the answer has to arrive. A
        /// closure rather than a value because the reader may open a publication *while* the
        /// backoff loop is waiting, and a value captured at `init` would be stale by then.
        /// The app layer owns the state (`StoryArcApp.reading`); this view only asks.
        isReading: @escaping @MainActor () -> Bool = { false },
        /// How often the app layer has asked for the exhaustive shelves list — see
        /// ``isShowingShelves``. The same counter idiom as ``showLibrary``, for the same reason:
        /// where this view has navigated to is `@State`, so the app layer changes a number
        /// rather than reaching in to push a screen onto a stack it is not inside.
        openShelvesRequest: Int = 0,
        browseRequest: LibraryBrowseRequest? = nil
    ) {
        self.model = model
        self.surface = surface
        self.progress = progress
        self.showLibrary = showLibrary
        self.onOpen = onOpen
        self.onListen = onListen
        self.isReading = isReading
        self.openShelvesRequest = openShelvesRequest
        self.browseRequest = browseRequest

        _pins = State(initialValue: CertificatePins.app)
    }

    // `open(_:)` used to be here, and nothing on this screen calls it any more: every cover
    // and every search result leads to the publication's page, and the page is what reaches
    // the reader. `onOpen` is still the library's one way out to a reader — it is handed to
    // `publicationPages(in:onOpen:)` below and to the source browsers, which open a server's
    // or a share's file directly because it is not a publication the library holds yet.

    /// What the reader has picked, when they are picking.
    ///
    /// Held here rather than in either layout: a reader may switch between the grid and the
    /// list mid-selection and should not lose what they picked.
    @State var selection = LibrarySelection()

    /// Which column a collapsed window opens on — see ``LibraryView/container``.
    ///
    /// A phone, and an iPad in Slide Over, collapse the split into one stack, and the platform
    /// picks which column is on top of it. Left to the platform that is "the last column that
    /// displays useful information", and the detail column always has a sentence in it, so the
    /// answer could be the empty pane. This says the shelf. The binding is two-way: choosing a
    /// cover moves it to `.detail`, and going back moves it home.
    @State var compactColumn: NavigationSplitViewColumn = .sidebar

    /// What the detail column shows: the page a cover chose, and whatever that page pushed.
    ///
    /// Owned here because the shelf column has to write it — a cover there cannot push into
    /// a stack it is not inside. See ``OpenPublicationRoute``.
    /// What is open beside the shelf.
    ///
    /// Type-erased rather than `[PublicationRoute]`, because a cell standing for a series
    /// opens the series here and a cell standing for a publication opens its page, and one
    /// column shows both. Both destinations are registered on it — see `publicationPages`.
    @State var detailPath = NavigationPath()

    /// Whether the exhaustive shelves list is open beside (or in place of) the shelf.
    ///
    /// `navigation-shell`: "A shelf (and any library section) opened from the navigation
    /// belongs to the Library destination." The app layer counts ``openShelvesRequest`` up and
    /// switches the selected tab in the same step; this view answers by opening the screen on
    /// its own stack.
    @State var isShowingShelves = false
    /// The last ``openShelvesRequest`` this view answered. The first request after launch
    /// arrives with the view itself, because that tap is what creates the Library tab, so a
    /// plain `onChange` never saw it change.
    @State private var answeredShelvesRequest = 0
    @State var answeredBrowseRequest: Int?

    public var body: some View {
        container
            // The shelf, asked for by name.
            .onChange(of: browsing) { _, destination in openSource(destination) }
            .onChange(of: browseRequest, initial: true) { _, request in answerBrowse(request) }
            .onChange(of: openShelvesRequest, initial: true) { _, request in
                guard request != answeredShelvesRequest else { return }
                answeredShelvesRequest = request
                isShowingShelves = true
            }
            // `local-library`, both halves, through one presentation: a folder picked here is
            // reachable again after a restart — the security-scoped bookmark in the model —
            // and a file brought in from elsewhere is copied into storage the app owns, with
            // a refusal that names it.
            //
            // **One, because two did not work.** This was a `.fileImporter` for folders and a
            // `.importingPublications` for files, stacked on this same view, and SwiftUI
            // presented only the lower of the two. *Add a folder* therefore opened nothing on
            // a device while *Open a file* worked, which is the shape the 2026-09-02 sweep
            // photographed by failing to. ``LocalPickerTests`` counts the presentations so it
            // cannot come back.
            .pickingLocalLibrary(into: model, pick: $picking)
            // The other three kinds, and the connections behind them. Shared with Home,
            // which draws the same empty state — see ``AddingSources``.
            .addingSources(to: model, pins: pins, sheet: $addingSource)
            .refreshConflictNotice(progress: progress) // task 2.9 — see RefreshConflicts.swift
    }

    /// The library itself: the grid or the list, and the chrome that belongs to it.
    var libraryColumn: some View {
        VStack(spacing: 0) {
            // Above the shelf and inside the layout, not floating over it. The notice this
            // replaced was a glass capsule in the `safeAreaBar` below, which put a sentence
            // over whatever cover happened to scroll under it — see ``SkippedNotice``.
            //
            // The shelf only. The toast appeared on Library, Search and Downloads alike,
            // which is three surfaces reporting one folder walk; this belongs to the one
            // that walked it.
            if surface == .shelf {
                SkippedNotice(skipped: model.skipped) { model.dismissSkipped() }
            }
            if surface == .shelf, !selection.isActive {
                LibraryShelvesPicker(selected: .library) { isShowingShelves = true }
            }
            shelf
        }
    }

    private var shelf: some View {
        // `publicationPages(in:onOpen:)` used to be attached here. It is registered by
        // ``LibraryView/container`` instead, once per branch — because *which* navigation
        // container holds the registration is the whole of what makes a cover open a pane
        // rather than push a page, and this file must not be able to answer that question
        // twice. See `LibraryPanes.swift`.
        searching(content)
            // The title becomes the selection state while one is running, which is the
            // first of the three things Photos, Files and Mail all do and StoryApp did
            // none of: with the count in the navigation bar, no bottom bar has to carry a
            // label, and the bottom bar was full-bleed with a left-aligned label precisely
            // because it did. Inline for the duration, so the count sits on one line
            // beside *Done* rather than under a large title that has nothing to say.
            .navigationTitle(selection.isActive ? selectionTitle : title)
            // `#if os(iOS)` around both of the modifiers below, and around nothing else:
            // `swift test` builds this package for the host, and a navigation bar's display
            // mode and a tab bar are both things macOS does not have. Same guard, and same
            // reason, as `ReaderSystemChrome` and the pager's style.
            #if os(iOS)
            // Inline for the duration, so the count sits on one line beside *Done* rather
            // than under a large title that has nothing left to say.
            //
            // **`.large` on the other side of that question, and never `.automatic`, which
            // is what this line said for two days and what took the search field off the
            // Search tab.** `.automatic` and `.large` draw an identical navigation bar at the
            // root of a stack — the same large title, at the same 119.7 pt, 40.7 pt high —
            // and differ in exactly one thing: under `.automatic` the bar installs no
            // `.searchable` field, so it measures 106 pt instead of 166 pt and a reader who
            // taps *Search* gets a title, a scope bar and nothing to type in. Measured on
            // iOS 26.5 with the modifier absent (field), `.large` (field), `.inline` (field,
            // no large title) and `.automatic` (**no field**), one variable apart.
            //
            // So this is not a workaround for a default that happens to be unhelpful: at a
            // stack root `.automatic` has no previous navigation item to inherit from, and
            // saying "inherit" where there is nothing to inherit from is what the app should
            // never have said. `.large` states the mode this screen has always drawn.
            // ``LibrarySearchSurface`` states the field's placement as well, so the two
            // questions are independent from here on, and `SweepSearchTests` fails if either
            // regresses.
            .navigationBarTitleDisplayMode(selection.isActive ? .inline : .large)
            // **And the tab bar goes down for exactly as long as the selection is up.**
            // This is the line that fixes what the owner reported: the actions used to be
            // drawn in a bar stacked *above* the rounded glass tab bar, so the foot of the
            // screen showed two bars of two shapes at once. While a reader is picking, the
            // bottom of the screen is not for going somewhere else — it is for acting on
            // what was picked — which is why every Apple app with a selection takes its own
            // tab bar down and puts it back on the way out. `BulkSelectionChromeTests`
            // pins it, and the way out stays in the navigation bar throughout so nothing
            // is stranded by it.
            .toolbar(selection.isActive ? .hidden : .automatic, for: .tabBar)
            #endif
            .toolbar { if surface == .shelf { toolbarItems }; ActivityToolbarItem(model: model, stripNotice: selection.isActive ? nil : model.stripNotice) }
            // Reloaded on every appearance, which is what makes the bar under a
            // cover reflect the page the reader just reached.
            .task {
                model.restoreFolders()
                await model.refreshProgress()
                await model.resolveSources(credentials: credentials, pins: pins)
                // And keeps asking while anything is away, per `sources`' backoff. After
                // the probe rather than beside it: the loop stops as soon as nothing is
                // unreachable, so started before the first answer it would stop before
                // there was one.
                await model.retryUnreachableSources(
                    credentials: credentials,
                    pins: pins,
                    isReading: isReading
                )
            }
            .modifier(
                SourceRetryTriggers(
                    model: model,
                    isReading: isReading,
                    credentials: credentials,
                    pins: pins
                )
            )
            // 10.5: the foreground reconcile moved to `AppShell`, so it runs whichever tab
            // is on screen rather than only this one.
            // `sources` names pull-to-refresh: a refresh "re-fetches the catalogue in the
            // background" and updates the view "incrementally rather than clearing it".
            //
            // What it re-fetches is what the shelf is showing, which ``ShelfRefresh`` decides
            // and a test can reach. This used to ask every server and walk every folder on
            // every pull, so a reader on a metered link paid for their whole library because
            // they pulled a shelf narrowed to one folder.
            //
            // Only the network half is scoped. Asking the filesystem whether a folder is
            // still readable costs no data and no wait, so it is never the half a plan
            // skips: a shelf narrowed to one server used to leave a folder that had gone
            // reading *Connected*, and its empty shelf saying nothing had arrived yet.
            //
            // `origin: .pulled` is what keeps one refresh to one indicator. SwiftUI awaits
            // this closure and draws its own spinner for as long as it runs, so the strip
            // below stays quiet — see ``SourceRefreshOrigin``.
            .refreshable {
                model.resolveLocalSources()
                let plan = ShelfRefresh.of(model.query.scope, in: model.registry)
                if plan.asksNetwork {
                    await model.resolveSources(
                        credentials: credentials, pins: pins, origin: .pulled
                    )
                }
                if plan.walksFolders { await model.rescan() }
            }
            // A bar, so the notice floats on glass and the shelf fades out beneath it
            // rather than being clipped by it. Above the tab bar, which the system insets
            // for — the reason cover titles used to render *behind* the floating search
            // pill is that there was no tab bar for it to inset against.
            .safeAreaBar(edge: .bottom) { bottomBar }
    }

    // `title` and `selectionTitle` used to be here. They are in `LibraryTitles.swift`, lifted
    // whole when this file reached the 400-line cap and the shelf gained the grouping choice
    // above.
}
