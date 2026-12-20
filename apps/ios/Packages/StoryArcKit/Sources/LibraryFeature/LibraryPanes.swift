import SwiftUI

import StoryArcCore

/// The library beside the page on a wide window, and the library alone everywhere else.
///
/// Split out of `LibraryView.swift` because that file sits eleven lines under SwiftLint's
/// 400-line cap and `swiftlint --strict` makes the warning an error. The seam is a real one:
/// everything here answers one question — which navigation container a cover's link lands in
/// — and nothing else in the view answers it at all.
///
/// ## What was decided, and what was rejected
///
/// `publication-detail` asks for the page "beside the library rather than over it" in a wide
/// window, and iOS had no second pane to put it in. Three shapes could have given it one:
///
/// 1. **A `NavigationSplitView` as the shell**, replacing the `TabView`.
/// 2. **A hybrid** — the split on iPad, the tab bar on iPhone.
/// 3. **A split inside the destination**, which is this.
///
/// The first two are refused by `native-experience`, not by taste. *The two platforms reach
/// the same destinations differently* states the mechanism outright: "iOS presents it as a
/// tab bar that adapts into a sidebar in a wide window". A shell that stops being a tab bar on
/// an iPad stops satisfying that sentence, and a hybrid stops satisfying it on exactly the
/// device this work is for. ``AppShell`` keeps its `TabView`, its `.sidebarAdaptable`, its
/// minimise behaviour and its bottom accessory, and none of them is touched from here.
///
/// So the split is *inside* the Library destination, which is the thing `publication-detail`
/// names — "beside **the library**". That also answers the tombstone this change deletes from
/// `PublicationRoute.swift`, which feared "a second, disagreeing navigation": a list and its
/// detail are not a second destination set. Nothing in this file names a destination, and the
/// three the shell offers are unchanged and unchanged in number.
///
/// ## Why the whole shelf is not given a pane
///
/// Home keeps its stack, and deliberately. *Tablet and large screens* says the content area
/// "shows the destination the reader is in and nothing else — the home surface's continue
/// row, or the library's cover grid". Home's content area is the editorial surface; a pane
/// permanently open beside it, holding a sentence about covers, is the second thing that
/// clause forbids. Downloads, Search and the sidebar's own rows keep the push for a plainer
/// reason: each composes its own `NavigationStack` with destinations of its own, this pass
/// can photograph none of them, and a pane added to a surface nobody has watched is a
/// guess. That inconsistency is real, it is named in the handoff, and it is one file each to
/// close once the frames exist.
extension LibraryView {

    /// The navigation container this surface is composed in.
    ///
    /// **The registration of ``View/publicationPages(in:onOpen:)`` appears once per branch,
    /// and in the split it is in the detail column only** — registered in the leading column
    /// as well, the nearer one wins, the page pushes over the shelf and the second pane never
    /// draws anything. `PublicationPaneTests` fails if it moves.
    ///
    /// **What this file first believed, and what the runtime said.** The first version relied
    /// on a cover's `NavigationLink(value:)` in the leading column landing in the detail
    /// column's stack, and quoted the documentation for it. It does not: a link searches the
    /// stacks around it and then its own column, finds no destination there, and — in
    /// SwiftUI's own words in the log — *cannot be activated*. For a day every cover on the
    /// shelf did nothing, on every device, with every gate green. So the leading column now
    /// hands its covers ``OpenPublicationRoute``, which writes the detail stack's path
    /// directly, and the detail stack is bound to that path. The proof is a phone opening a
    /// page from the shelf and `SweepIpadPanes` photographing the page beside it; the source
    /// tests are tripwires.
    ///
    /// One container, never two chosen by width. A branch on the size class would rebuild the
    /// whole subtree the moment an iPad left Split View, and *A layout the window is too small
    /// for* requires widening to restore the second pane "without losing position". Below the
    /// regular size class the split collapses to one column: choosing a cover shows the detail
    /// column with the page on its path, and popping the page brings the shelf back.
    @ViewBuilder
    var container: some View {
        if surface == .shelf {
            NavigationSplitView(preferredCompactColumn: $compactColumn) {
                libraryColumn
                    // How a cover here opens its page — see ``OpenPublicationRoute``. One
                    // route rather than an append: a second cover replaces the page beside
                    // the shelf rather than stacking on it, which is what `SweepIpadPanes`
                    // photographs as *second choice keeps the shelf still*. A collapsed window
                    // then shows the detail column.
                    .environment(\.openPublicationRoute, OpenPublicationRoute { route in
                        detailPath = NavigationPath([route])
                        compactColumn = .detail
                    })
                    // A series opens beside the shelf as a publication does. Type-erased
                    // rather than a second stack: both destinations are registered on the
                    // detail column already, and `NavigationPath` is what lets one path
                    // hold both.
                    .environment(\.openSeriesRoute, OpenSeriesRoute { route in
                        detailPath = NavigationPath([route])
                        compactColumn = .detail
                    })
                    // The leading column is the *shelf*, not a list of places to go, so it is
                    // given a shelf's width rather than a sidebar's ~320 points.
                    //
                    // **Corrected on 2026-09-06.** This said ``CoverGrid`` "steps its covers
                    // up past 900 points of shelf", offered as the reason for the cap — and
                    // the cap is 760, so the library shelf never reaches that tier at all.
                    // What 760 actually buys is the middle tier, five columns of cover, and a
                    // detail column the shelf does not eat. The minimum is the floor this
                    // refuses to go under whatever the window does. The wide tier moved to
                    // 840 the same day, which 760 still does not reach.
                    .navigationSplitViewColumnWidth(min: 320, ideal: 480, max: 760)
            } detail: {
                NavigationStack(path: $detailPath) {
                    PublicationDetailPlaceholder()
                        .publicationPages(in: model, onOpen: onOpen, onListen: onListen)
                        // A server browsed from the shelf's own offer lands beside the shelf
                        // too, rather than over it. It is the same verb as choosing a cover —
                        // *show me this* — and giving it the other column would put the one
                        // navigation this screen has in two places.
                        .navigationDestination(for: SourceDestination.self) { destination in
                            sourceScreen(destination)
                        }
                        // The exhaustive shelves list, opened from outside this screen —
                        // see ``LibraryView/isShowingShelves``. Beside the shelf, the same
                        // column a cover's page and a browsed source land in.
                        .navigationDestination(isPresented: $isShowingShelves) {
                            ShelvesView(model: model, onOpen: onOpen)
                        }
                }
            }
            // `.balanced`, because the leading column is the point of the screen. The default
            // gives the detail column prominence and lets the other one be pushed aside, which
            // is right when the first column is a table of contents and wrong when it is the
            // library.
            .navigationSplitViewStyle(.balanced)
            // The split view offers its own sidebar toggle, and on an iPad the shell already
            // draws one for `.sidebarAdaptable`. Two toggles a thumb apart, meaning different
            // things, is the "second, disagreeing navigation" for real — and a reader who
            // collapsed the shelf away would be left on a destination showing none of it.
            .toolbar(removing: .sidebarToggle)
            // A collapsed window shows one column, and the detail column's root is a sentence
            // about nothing having been chosen. When the page is popped the reader is going
            // back to the shelf, not to that sentence.
            .onChange(of: detailPath) { _, path in
                if path.isEmpty { compactColumn = .sidebar }
            }
            // A collapsed window opening the shelves list from outside needs the same
            // hand-off `openPublicationRoute` and `openSeriesRoute` already give a cover:
            // the detail column is where the destination is registered, so that is the
            // column the reader has to be looking at.
            .onChange(of: isShowingShelves) { _, isShowing in
                compactColumn = isShowing ? .detail : .sidebar
            }
        } else {
            NavigationStack(path: $detailPath) {
                libraryColumn
                    .publicationPages(in: model, onOpen: onOpen, onListen: onListen)
                    .navigationDestination(for: SourceDestination.self) { destination in
                        sourceScreen(destination)
                    }
                    .navigationDestination(isPresented: $isShowingShelves) {
                        ShelvesView(model: model, onOpen: onOpen)
                    }
            }
        }
    }

    /// Answers a request from outside the Library tab to open one source's own browser.
    func answerBrowse(_ request: LibraryBrowseRequest?) {
        guard let request, request.sequence != answeredBrowseRequest else { return }
        answeredBrowseRequest = request.sequence
        serverSearch = ""
        browsing = .browser(request.sourceID)
    }

    /// The search text, written straight through to the query.
    ///
    /// `@Bindable` on the model would be the idiomatic shape, and it cannot be
    /// used here: the model is a `let` owned by the app layer, not state this view
    /// creates. A binding does the same job without pretending otherwise.
    var searchBinding: Binding<String> {
        Binding(get: { model.query.search }, set: { model.query.search = $0 })
    }

    /// Opens a source's screen as one more page on the stack's path.
    ///
    /// Not as an item destination: a series page opened from the source's shelf is a value on
    /// the path, and SwiftUI stacks every path page before every item page, so the series
    /// opened under the shelf. Both are path pages now, in the order they were opened.
    func openSource(_ destination: SourceDestination?) {
        guard let destination else { return }
        browsing = nil
        detailPath.append(destination)
        compactColumn = .detail
    }

    /// Which of a source's two screens this destination asks for — see ``SourceDestination``.
    ///
    /// Registered once per branch, as the publication page is, so the shelf's footer and a
    /// search result land in the same column and the reader meets one back gesture either
    /// way. A source the registry has since let go draws nothing rather than an empty
    /// screen: the reader is already being told, on the shelf behind this, that it has gone.
    @ViewBuilder
    func sourceScreen(_ destination: SourceDestination) -> some View {
        if let source = model.registry[destination.sourceID] {
            switch destination {
            case .shelf: SourceShelfView(source: source, model: model)
            case .browser: browser(for: source)
            }
        }
    }

    /// The way in to one source, wherever it is being shown from.
    ///
    /// Not reachable from the shelf any more, and deliberately so: a configured server is
    /// not a place to go. It is reached from search, which is the tier `library-browsing`
    /// calls *reachable* — everything a server has that the app has not cached.
    func browser(for source: Source) -> some View {
        SourceBrowser(
            source: source,
            model: model,
            pins: pins,
            credentials: credentials,
            kavitaProgress: kavitaProgress,
            lists: model.serverLists,
            // This source's own rows, and no other's: a chapter id belongs to one server.
            publications: model.publications.filter { $0.sourceID == source.id },
            onOpen: onOpen,
            // Carried in so the server is asked the question the reader already typed,
            // rather than being opened at its list of libraries with an empty field.
            searching: serverSearch,
            onRetry: { await model.test(source) }
        )
    }
}
