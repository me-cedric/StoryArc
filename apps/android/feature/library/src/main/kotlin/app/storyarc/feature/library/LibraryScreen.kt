package app.storyarc.feature.library

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import app.storyarc.core.designsystem.control.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.theme.StoryArcTheme
import app.storyarc.core.designsystem.theme.rememberWindowClass
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.model.BulkSelection
import app.storyarc.core.model.LibraryLayout
import app.storyarc.core.model.LibraryQuery
import app.storyarc.core.model.LibraryScope
import app.storyarc.core.model.MatchGroup
import app.storyarc.core.model.Publication
import app.storyarc.core.model.RecentSearches
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceKind
import app.storyarc.core.model.SourceRegistry
import app.storyarc.core.persistence.LibraryPreferences
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The library — the exhaustive shelf, and only that.
 *
 * Four states, in the order a reader meets them: nothing added, a walk running, a shelf
 * narrowed to nothing, and the covers themselves. What used to be a bar of eight icons is
 * now a flexible bar with an overflow menu ([LibraryTopBar]) and a chip row of the controls
 * a reader actually touches ([LibraryControls]) — see `LibraryTopBar`'s own note for the
 * defect that forced it.
 *
 * `viewModel` is nullable so previews and the empty-state tests can render without
 * an Application — the screen is otherwise identical either way.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel? = null,
    /** The app's one pin set, so a pinned catalogue reads and re-reads like any other. */
    pins: CertificatePins = CertificatePins(),
    /**
     * Where the two shelf choices that are not on the query are written down.
     *
     * Handed in rather than opened here, so this screen never touches a `Context` for
     * storage and a preview can render without one. The app layer already holds the single
     * instance the view model reads its query and layout from, so there is one store and not
     * a second copy of it. Nullable for the same reason [viewModel] is: with no store the
     * two choices still work for the session, and only the launch forgets them.
     */
    preferences: LibraryPreferences? = null,
    /**
     * How the app layer reaches the reader. The library knows which publication
     * was chosen and where it lives; it does not know what a reader is.
     */
    onOpen: (Publication, String) -> Unit = { _, _ -> },
    /**
     * How the app layer reaches a publication's own page.
     *
     * The other verb `publication-detail` requires: "a publication's page SHALL be
     * reachable from every surface that shows a publication, and SHALL be distinguished
     * from resuming, which opens the book directly". Every cover on this screen — the grid,
     * the list and the search results — calls this. [onOpen] is left to the one affordance
     * that offers to resume, the continue-reading row.
     */
    onOpenPage: (Publication) -> Unit = {},
    onOpenSeries: (String) -> Unit = {},
    /**
     * How the app layer reaches Settings.
     *
     * The library does not know what a settings screen is, for the same reason it does
     * not know what a reader is: a feature module never depends on another feature
     * module. It reports that the reader asked.
     */
    onOpenSettings: () -> Unit = {},
    /**
     * How the app layer reaches a library that is not on this device.
     *
     * No longer reached from a strip of chips above the shelf — those went with the
     * per-source destinations — but still the one rule that decides what an unreachable or
     * refused source leads to, which is what [onFollowToSource] falls back to. Same
     * reasoning as `onOpen`: the library knows which library was chosen and does not know
     * what a browser is.
     */
    onBrowse: (Source) -> Unit = {},
    /**
     * Reaching a library that is not on this device, carrying the term that was searched.
     *
     * Defaults to [onBrowse] and drops the term: opening the library is the part that
     * matters, and an app layer that has not been taught to carry the term yet should still
     * get the reader there rather than nowhere.
     */
    onFollowToSource: (Source, String) -> Unit = { source, _ -> onBrowse(source) },
    /**
     * What *more from this library* at the foot of the shelf opens.
     *
     * A different screen from [onBrowse], and `library-browsing` makes the difference a
     * requirement: the publications a source holds beyond its slice "are rendered by the same
     * grid, the same cells and the same publication page as everything else", which a
     * catalogue browser's own cells are not. See `SourceShelfScreen`. Defaults to [onBrowse],
     * so a caller not yet taught the shelf still reaches that library rather than nowhere.
     */
    onMoreFrom: (Source) -> Unit = onBrowse,
    /**
     * Puts a running search to the server the library is filtered to.
     *
     * `kavita-server` asks a search within a Kavita source to reach the server; the field
     * above filters the local index, and this is the way across.
     */
    onSearchOnServer: (Source, String) -> Unit = { _, _ -> },
    /** Opens the add-a-catalogue sheet, which the app layer hosts. */
    onAddCatalogue: () -> Unit = {},
    /** Opens the collections screen, which the app layer hosts. */
    onOpenShelves: () -> Unit = {},
    /** Opens the add-a-Kavita-server sheet, which the app layer hosts. */
    onAddKavita: () -> Unit = {},
    onAddKomga: () -> Unit = {},
    onAddAudiobookshelf: () -> Unit = {},
    /** Opens the add-a-network-share sheet, which the app layer hosts. */
    onAddShare: () -> Unit = {},
    /** Asks every network source whether it is there. The app layer owns the secrets. */
    onProbeSources: (SourceRefreshOrigin) -> Unit = {},
    /** Marks a publication read or unread. The app layer owns the secrets it may need. */
    onMark: (Publication, Boolean) -> Unit = { _, _ -> },
    /** Adds to one of a server's reading lists. False when that server cannot hold it. */
    onAddToServerList: (suspend (Publication, ServerList) -> Boolean)? = null,
    /**
     * A download removed because the reader finished it, and how to put it back.
     *
     * `offline-downloads`: the removal "is undoable for 10 seconds". Held by the app layer,
     * which owns the file, and shown here because this is the screen a reader lands on when
     * the reader closes.
     */
    removedDownload: String? = null,
    onUndoRemoval: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current

    // The one input to the layout, and it is the window's own: no device check, no
    // posture check. When it says there is room, the app layer is drawing a navigation
    // rail beside this screen, and the two ways in that the rail already shows -- shelves
    // and settings -- come off the overflow menu rather than being offered twice.
    val windowClass = rememberWindowClass()

    // Hide-on-scroll, not pinned. `native-experience` asks for a scroll edge effect where
    // content meets chrome; on Material that is the flexible bar collapsing as the shelf
    // passes under it. A window under 480 dp tall (25.2) takes the small bar, and the strip
    // of chips under it scrolls away too: [LibraryFrame].
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val compactHeight = isCompactHeight(with(LocalDensity.current) { windowHeight.toDp() }.value.toInt())
    val topBarScroll = if (compactHeight) {
        TopAppBarDefaults.enterAlwaysScrollBehavior()
    } else {
        TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    }

    var restarting by remember { mutableStateOf<Publication?>(null) }

    // `library-browsing`'s *A publication's actions wherever it is drawn*: every cell this
    // screen draws builds its own long-press menu from this, rather than opening a sheet
    // this screen owns -- see [PublicationActionMenu].
    val publicationActions = PublicationActionCallbacks(
        onMark = onMark,
        onRestart = { restarting = it },
        onShowDetails = onOpenPage,
        onAddToServerList = onAddToServerList,
    )

    /**
     * What the reader has picked, when they are picking.
     *
     * `collections-and-reading-lists`: publications "can be selected in bulk from the
     * library". Held here rather than in either layout, because the reader may switch
     * between the grid and the list mid-selection and should not lose what they picked.
     */
    var selection by remember { mutableStateOf(LibrarySelection()) }
    /** Whether the add-to sheet is open over the whole selection rather than one cover. */
    var isShelvingSelection by remember { mutableStateOf(false) }
    /**
     * Whether the reader has asked to download the selection.
     *
     * Held here rather than inside the bar because the bar is a `Scaffold`'s `topBar` slot,
     * measured for the height of a bar, and the two dialogs the request opens are windows.
     * See [BulkDownloadPrompt].
     */
    var isDownloadingSelection by remember { mutableStateOf(false) }
    /** The last bulk action, until its ten seconds are up. */
    var undo by remember { mutableStateOf<BulkUndo?>(null) }

    /**
     * The library's primary axis: everything, or only what can be read with no network.
     *
     * Read from [preferences] rather than started at its default, because `library-browsing`
     * says the scope "persists until changed" and a launch is not a change. The failure the
     * *Scoping to one source* scenario is written against is a reader who left the shelf
     * narrowed, comes back to what looks like an empty library, and has nothing on screen
     * telling them why — and reopening wide is only the other half of the same failure: the
     * app silently undoing a decision, and the reader with no way to know it did.
     *
     * Still [rememberSaveable] as well as stored. The two answer different questions: the
     * saver carries the choice through a rotation or a process death mid-session without a
     * disk read, and the store carries it across the launch. Losing either is visible.
     */
    var availability by rememberSaveable {
        mutableStateOf(LibraryAvailability.named(preferences?.availability()))
    }

    /**
     * The download group of the filter, which is a facet rather than an axis.
     *
     * Beside [availability] and not inside it: [DownloadFilter] sets out why the two are
     * different questions. Stored the same way, and for the same clause —
     * `library-browsing` asks that "when a user leaves the library and returns, active
     * filters are still applied", and a relaunch is a return.
     */
    var downloads by rememberSaveable {
        mutableStateOf(DownloadFilter.named(preferences?.downloadFilter()))
    }

    /**
     * Whether a cell stands for a series or for one issue.
     *
     * Read from [preferences] and held in [rememberSaveable] for [availability]'s two
     * reasons: the saver carries the choice through a rotation, and the store carries it
     * across the launch. `library-browsing` asks the choice to persist across visits, and a
     * relaunch is a return.
     */
    var grouping by rememberSaveable {
        mutableStateOf(LibraryGrouping.named(preferences?.grouping()))
    }

    // Written down as the reader chooses, not on the way out. This screen has no moment it
    // could call "the way out": a reader leaves it for a book, for another destination, or
    // by the system killing the process behind them -- and a choice written only on a tidy
    // exit is a choice lost to every untidy one.
    val chooseAvailability: (LibraryAvailability) -> Unit = { choice ->
        availability = choice
        preferences?.saveAvailability(choice.name)
    }
    val chooseDownloads: (DownloadFilter) -> Unit = { choice ->
        downloads = choice
        preferences?.saveDownloadFilter(choice.name)
    }
    val chooseGrouping: (LibraryGrouping) -> Unit = { choice ->
        grouping = choice
        preferences?.saveGrouping(choice.name)
    }

    // Android hands a picked folder over as a tree `Uri` and grants access to it
    // only for this process — until the app asks for the grant to be persisted,
    // which can only be done here, with the result in hand. That single call is
    // what makes `local-library`'s "reachable after a device restart" true.
    val pickFolder = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { tree ->
        if (tree != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            viewModel?.addFolder(tree)
        }
    }

    // `sources` asks for "a single unobtrusive indicator" saying that content is cached and
    // when it was last refreshed. It leaves as soon as a walk finishes: at that point the
    // shelf is not cached, it is current, and a notice still claiming otherwise would be the
    // indicator lying quietly in the corner. iOS shows the same line above its grid.
    val cachedAt by (viewModel?.cachedAt ?: MutableStateFlow(null)).collectAsStateWithLifecycle()
    val refreshing by (viewModel?.refreshing ?: MutableStateFlow(null)).collectAsStateWithLifecycle()

    // Everything, rather than a list of comic types. A provider resolves `.cbz` through
    // `MimeTypeMap`, which has never heard of it, so it answers `application/octet-stream` --
    // a filter naming the comic types would grey out every comic on the device. The refusal
    // below is what actually decides, and it names the format it refused.
    val importFile = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { file -> if (file != null) viewModel?.importFile(file) }

    LaunchedEffect(viewModel) {
        viewModel?.restoreFolders(pins)
        // So a publication downloaded from a server joins the one library, rather than being
        // reachable only by browsing back to the server it came from.
        viewModel?.adoptDownloads()
        onProbeSources(SourceRefreshOrigin.AUTOMATIC)
    }

    // The retry loop runs in the view model's scope, which outlives this screen, so it has
    // to be told when nobody is looking. iOS needs no equivalent: its loop runs from a
    // `task` modifier and is cancelled with the view.
    DisposableEffect(viewModel) {
        onDispose { viewModel?.stopRetrying() }
    }

    // On resume, not on first composition. The comic reader is a composable in the
    // same activity and the EPUB reader is an activity of its own, so "the reader
    // closed" reaches this screen two different ways — and only one of them
    // recomposes it. Resuming covers both.
    //
    // 10.5: the folder reconcile itself moved to `Destination`, so it runs whichever
    // destination is on screen rather than only this one.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel?.refreshProgress()
        // Settings is where an imported copy is deleted, and a library that only read the
        // store at startup would keep offering a book whose bytes are gone.
        viewModel?.refreshImports()
    }
    val publications by (viewModel?.publications ?: MutableStateFlow(emptyList()))
        .collectAsStateWithLifecycle()
    val scanState by (viewModel?.scanState ?: MutableStateFlow(LibraryScanState.Idle))
        .collectAsStateWithLifecycle()
    val unavailable by (viewModel?.unavailableFolders ?: MutableStateFlow(emptyList<String>()))
        .collectAsStateWithLifecycle()
    val skipped by (viewModel?.skipped ?: MutableStateFlow(SkippedPublications()))
        .collectAsStateWithLifecycle()
    val visible by (viewModel?.visible ?: MutableStateFlow(emptyList<Publication>()))
        .collectAsStateWithLifecycle()
    val continueReading by (viewModel?.continueReading ?: MutableStateFlow(emptyList<Publication>()))
        .collectAsStateWithLifecycle()
    val registry by (viewModel?.registry ?: MutableStateFlow(SourceRegistry()))
        .collectAsStateWithLifecycle()
    val query by (viewModel?.query ?: MutableStateFlow(LibraryQuery()))
        .collectAsStateWithLifecycle()
    val layout by (viewModel?.layout ?: MutableStateFlow(LibraryLayout.GRID))
        .collectAsStateWithLifecycle()
    val recentSearches by (viewModel?.recentSearches ?: MutableStateFlow(RecentSearches()))
        .collectAsStateWithLifecycle()

    // Named, not swallowed. `local-library` forbids a generic failure elsewhere and there is
    // no reason an import should be the exception.
    val importFailure by (viewModel?.importFailure ?: MutableStateFlow<ImportFailure?>(null))
        .collectAsStateWithLifecycle()
    importFailure?.let { failure ->
        // 10.8: the same sentence open-in refuses a format with, so both paths name the
        // format and the current list rather than the import path's own, shorter one.
        val message = failure.detected?.let { detected ->
            stringResource(R.string.open_in_unsupported, failure.name, detected)
        } ?: stringResource(R.string.library_import_failed, failure.name)
        AlertDialog(
            onDismissRequest = { viewModel?.dismissImportFailure() },
            title = { Text(stringResource(R.string.library_import_failed_title)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { viewModel?.dismissImportFailure() }) {
                    Text(stringResource(R.string.library_import_dismiss))
                }
            },
        )
    }
    val groups by (viewModel?.matchGroups ?: MutableStateFlow(emptyList<MatchGroup>()))
        .collectAsStateWithLifecycle()

    // Task 2.9: a conflict a background refresh found, same notice the series screen shows
    // for its own pull.
    RefreshConflictNotice(viewModel)

    // The shelf as the primary axis and the download group leave it. One pass each over an
    // already-sorted list, so narrowing and widening never re-orders what the reader is
    // looking at.
    val shown = remember(visible, availability, downloads, registry, viewModel) {
        visible
            .narrowedTo(availability, registry)
            .narrowedTo(downloads) { viewModel?.isOnDevice(it) == true }
    }

    val snackbars = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.downloads_undo)
    val removedMessage = removedDownload?.let {
        stringResource(R.string.downloads_removed_after_finishing, it)
    }
    LaunchedEffect(removedMessage) {
        val message = removedMessage ?: return@LaunchedEffect
        // Ten seconds, which is what the spec promises, rather than the platform's default
        // few. A reader who has just closed a book is not looking at the library yet.
        val answer = snackbars.showSnackbar(
            message = message,
            actionLabel = undoLabel,
            duration = SnackbarDuration.Indefinite,
        )
        if (answer == SnackbarResult.ActionPerformed) onUndoRemoval()
    }

    BulkUndoEffect(undo, snackbars, viewModel, publications, onMark) { undo = null }

    Scaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        containerColor = palette.surfaceCanvas,
        snackbarHost = { SnackbarHost(snackbars) },
        topBar = {
            // **Selecting swaps the bar rather than adding one at the foot.** Material's
            // answer to a selection mode is a contextual top app bar, and the bottom of an
            // Android window already belongs to the navigation bar — see
            // `LibrarySelectionTopBar`, which also records why this diverges from iOS on
            // purpose rather than by neglect.
            if (selection.isActive && viewModel != null) {
                LibrarySelectionTopBar(
                    selection = selection,
                    onSelectionChange = { selection = it },
                    onAddToShelf = { isShelvingSelection = true },
                    onDownload = { isDownloadingSelection = true },
                    onMarkRead = {
                        val changing = BulkSelection.marking(
                            selection.ids,
                            read = true,
                            finished = viewModel.finishedPublications(),
                        )
                        publications.filter { it.id in changing }.forEach { onMark(it, true) }
                        undo = BulkUndo(BulkUndo.Kind.Read(true), changing)
                    },
                )
            } else {
                LibraryTopBar(
                    scrollBehavior = topBarScroll,
                    // The way in. The way out is the close affordance the contextual bar
                    // puts at its start, so this menu gains no half-useful entry.
                    onSelect = if (viewModel != null && publications.isNotEmpty()) {
                        { selection = selection.begin() }
                    } else {
                        null
                    },
                    // A wide window already shows both of these as rail items, and a menu
                    // that repeated them would be two ways to one place.
                    onOpenShelves = if (windowClass.showsSidebar) null else onOpenShelves,
                    onOpenSettings = if (windowClass.showsSidebar) null else onOpenSettings,
                    compactHeight = compactHeight,
                )
            }
        },
        bottomBar = {
            // Which of the two lines this strip carries is [LibraryFootNotices]'s answer,
            // where the order is written down and a test can reach it. A source that has
            // never answered is named here rather than counted: `library-browsing`'s *A
            // source that has never been reached* asks the library to name it and to offer
            // to try again, and the strip is drawn whatever the shelf holds, so the rest of
            // the library stays complete and usable while it says so.
            LibraryFootNotices(
                unavailableFolders = unavailable,
                sources = registry.sources,
                onRepickFolder = { pickFolder.launch(null) },
                // Every source, as [LibraryAway]'s retry does. The reader is asking for the
                // library again, and the one that never answered is the one this line names.
                onRetrySources = { onProbeSources(SourceRefreshOrigin.AUTOMATIC) },
            )
        },
    ) { insets ->
        LibraryFrame(compactHeight, Modifier.fillMaxSize().padding(insets)) {
            // No strip of per-source chips: `library-browsing` presents every source as one library.
            header {
                // Above the shelf and inside the layout, so it takes its own space rather than
                // floating over artwork. `library-browsing`: the notice "does not float over the
                // shelf's content in a way that obscures a cover".
                if (viewModel != null) {
                    SkippedNotice(skipped = skipped, onDismiss = viewModel::dismissSkipped)
                }

                KavitaSearchOffer(registry, query, onSearchOnServer)

                // Above the refreshable area, not inside it: pulling on a search field means
                // nothing, and an indicator that comes down over the controls hides the two
                // chips saying what the shelf underneath is narrowed to.
                if (viewModel != null && publications.isNotEmpty()) {
                    // **The search bar is gone from here, and that is the change.** It used to sit
                    // above these controls, and the comment that held its place explained how to
                    // keep it from collapsing itself — "one bar, above the branch rather than
                    // inside it", because a bar rebuilt with the branch threw away every remote
                    // answer that had arrived. The advice was right and the placement was the
                    // problem: a field belonging to this screen made searching something a reader
                    // does *to* the shelf, and `navigation-shell` now says search "SHALL be a place
                    // a reader arrives at, and no control SHALL change shape or position to become
                    // it". The bar is `SearchScreen`'s, one tap away in the navigation bar from
                    // here and from Home.
                    // What stays is the narrowing below, which is a different job: these chips
                    // filter the shelf a reader is looking at. Search spans every source.
                    LibraryControls(
                        query = query,
                        registry = registry,
                        layout = layout,
                        availability = availability,
                        downloads = downloads,
                        grouping = grouping,
                        onAvailabilityChange = chooseAvailability,
                        onQueryChange = viewModel::setQuery,
                        onDownloadsChange = chooseDownloads,
                        onGroupingChange = chooseGrouping,
                        onLayoutChange = viewModel::setLayout,
                        // One action, everything it undoes. The library filter and the download
                        // group are cleared with the rest of them, so there is no state a reader
                        // can be left in without noticing. [LibraryNarrowing] decides what "all
                        // of them" means, and the badge beside this button counts the same value.
                        onClearFilters = {
                            val cleared = LibraryNarrowing(query, downloads, availability).cleared()
                            chooseAvailability(cleared.availability)
                            chooseDownloads(cleared.downloads)
                            viewModel.setQuery(cleared.query)
                        },
                        viewModel = viewModel,
                    )
                    LibraryNotices(
                        cachedAt,
                        refreshing,
                        registry,
                        publications,
                        scanningFound = (scanState as? LibraryScanState.Scanning)?.found,
                        onCancelScan = { viewModel.cancelScan() },
                    )
                }
            }

            // Pull to refresh, and no refresh button. Android was the only platform
            // carrying both, and the gesture is the one Material names for a shelf that
            // re-reads itself. What it re-fetches is what the shelf is showing, which
            // [ShelfRefresh] decides, records the two costs of, and a test can reach.
            PullToRefreshBox(
                isRefreshing = isRefreshingShelf(scanState, refreshing),
                onRefresh = {
                    val plan = ShelfRefresh.of(query.scope, registry)
                    if (plan.walksFolders) viewModel?.rescan()
                    if (plan.asksNetwork) {
                        onProbeSources(SourceRefreshOrigin.PULLED)
                        viewModel?.readServers(pins)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    val state = scanState
                    when {
                        shown.isNotEmpty() && viewModel != null -> Shelf(
                            viewModel = viewModel,
                            publications = shown,
                            continueReading = continueReading,
                            groups = groups,
                            query = query,
                            layout = layout,
                            availability = availability,
                            downloads = downloads,
                            grouping = grouping,
                            selection = selection,
                            onSelectionChange = { selection = it },
                            onOpen = onOpen,
                            onOpenPage = onOpenPage,
                            onOpenSeries = onOpenSeries,
                            actions = publicationActions,
                            onMoreFrom = onMoreFrom,
                            sources = registry.sources,
                        )

                        // A library that is not empty but looks it. `library-browsing`
                        // forbids showing that silently: say what is narrowing it and
                        // offer one action to undo.
                        publications.isNotEmpty() && viewModel != null ->
                            NarrowedToNothing(
                                query = query,
                                isOnDeviceOnly = availability.isNarrowing &&
                                    visible.isNotEmpty(),
                                // Everything this button claims to undo, the download group
                                // included. One that left a facet set would leave the shelf
                                // as empty as it found it. The search goes too, because the
                                // term is one of the four ways to arrive at this state.
                                onClear = {
                                    val cleared = LibraryNarrowing(query, downloads, availability)
                                        .cleared(includingSearch = true)
                                    chooseAvailability(cleared.availability)
                                    chooseDownloads(cleared.downloads)
                                    viewModel.setQuery(cleared.query)
                                },
                                // Offered only when the axis is what is hiding things.
                                onWiden = if (availability.isNarrowing) {
                                    { chooseAvailability(LibraryAvailability.EVERYTHING) }
                                } else {
                                    null
                                },
                            )

                        state is LibraryScanState.Scanning -> Scanning(
                            found = state.found,
                            onCancel = { viewModel?.cancelScan() },
                        )

                        // The first thing a reader ever sees when they own nothing: one
                        // sentence, one action that opens a comic with nothing to configure
                        // first, and one plain secondary behind which the four kinds of
                        // place are named. It had been written, translated and reachable by
                        // nobody — the call here resolved to the superseded overload next
                        // door, which put the four transports on the screen in the order
                        // `sources` forbids and offered no way to open a comic at all.
                        registry.sources.isEmpty() -> EmptyLibrary(
                            onOpenFile = { importFile.launch(arrayOf("*/*")) },
                            onAddFolder = { pickFolder.launch(null) },
                            onAddCatalogue = onAddCatalogue,
                            onAddKavita = onAddKavita,
                            onAddKomga = onAddKomga,
                            onAddAudiobookshelf = onAddAudiobookshelf,
                            onAddShare = onAddShare,
                        )

                        // Sources are configured and the shelf is still bare. Two ways to
                        // arrive and they are not the same fact, so they do not get the same
                        // sentence — see [LibraryAway]. What stood here was the source list,
                        // which is the plumbing wearing the shelf's clothes: §6.2 of the
                        // direction puts connections in Settings and nowhere else on the
                        // browse path, and task 2.4 of `one-library-three-destinations`
                        // asked for it to go. iOS removed its own.
                        else -> LibraryAway(
                            isEverythingAway = everythingAway(registry),
                            // Both halves, as iOS's `retrySources` does: `sources` already
                            // retries on a backoff while the library is on screen, and this
                            // is the reader asking now. Asking the servers without walking
                            // the folders again would leave a reader whose only library is a
                            // folder pressing a button that cannot change anything.
                            onRetry = {
                                onProbeSources(SourceRefreshOrigin.AUTOMATIC)
                                viewModel?.rescan()
                            },
                            onOpenFile = { importFile.launch(arrayOf("*/*")) },
                        )
                    }
                }
            }
        }
    }

    // The count and the size, before anything is copied. Outside the `Scaffold` for the
    // reason `BulkDownloadPrompt` gives: the tap is in the top bar and a dialog is not.
    if (viewModel != null) {
        BulkDownloadPrompt(
            viewModel = viewModel,
            selection = selection,
            requested = isDownloadingSelection && selection.isActive,
            onSettled = { isDownloadingSelection = false },
            onChange = { undo = it },
        )
    }

    // The same sheet, handed the whole selection. `collections-and-reading-lists` asks for a
    // bulk add, and a bulk add is this sheet with more than one thing in it.
    if (isShelvingSelection && viewModel != null) {
        AddToShelfSheet(
            viewModel = viewModel,
            publications = publications.filter { it.id in selection },
            onDismiss = { isShelvingSelection = false },
            onMark = { changing, isRead -> changing.forEach { onMark(it, isRead) } },
            onAddToServerList = onAddToServerList,
            onChange = { undo = it },
        )
    }

    // `reading-progress` requires the clear to be confirmed. Outside the sheet because the
    // sheet dismisses itself on the way here, and destructive because it is: the position
    // is the only copy the app promises never to lose.
    val restart = restarting
    if (restart != null && viewModel != null) {
        RestartConfirmation(
            publication = restart,
            viewModel = viewModel,
            onDismiss = { restarting = null },
        )
    }
}

/**
 * The covers themselves, as a grid or as a list.
 *
 * Its own composable so the screen above reads as the four states it has, rather than as
 * one of them written out at length inside a `when`. The search field and the controls are
 * not here: they belong above the refreshable area, and the reader keeps them while the
 * shelf scrolls.
 */
@Composable
private fun Shelf(
    viewModel: LibraryViewModel,
    publications: List<Publication>,
    continueReading: List<Publication>,
    groups: List<MatchGroup>,
    query: LibraryQuery,
    layout: LibraryLayout,
    availability: LibraryAvailability,
    downloads: DownloadFilter,
    grouping: LibraryGrouping,
    selection: LibrarySelection,
    onSelectionChange: (LibrarySelection) -> Unit,
    /** Opens the book. Reached only from the continue-reading row, which offers a resume. */
    onOpen: (Publication, String) -> Unit,
    /** Opens a publication's page. Reached from every cover, in either layout. */
    onOpenPage: (Publication) -> Unit,
    onOpenSeries: (String) -> Unit,
    actions: PublicationActionCallbacks,
    /** *More from this library* at the foot: the sources, and what a tap on one does. */
    onMoreFrom: (Source) -> Unit,
    sources: List<Source>,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        val resume: (Publication) -> Unit = { publication ->
            viewModel.location(publication)?.let { onOpen(publication, it) }
        }
        // Read once per composition rather than per recomposition: the settings blob is
        // decoded on every call, and a language change recreates the activity, which takes
        // this composition with it. What it is for is [rememberShelfDivision].
        val locale = remember { viewModel.readerLocale() }

        // `library-browsing`: a series is one cell. See [ShelfRows].
        val rows = rememberShelfRows(publications, groups.isNotEmpty(), selection.isActive, grouping)
        val shelved = rows.shelved
        // What is drawn, which the headings are cut for too. See [libraryFallsBackToList].
        val drawn =
            if (libraryFallsBackToList(layout, LocalDensity.current.fontScale)) LibraryLayout.LIST else layout
        // The headings and the alphabet, which move together. See [ShelfDivision].
        val (sections, rail) = rememberShelfDivision(shelved, query, groups, drawn, locale)
        val narrowing = query.isNarrowed || selection.isActive ||
            availability.isNarrowing || downloads.isActive
        if (drawn == LibraryLayout.GRID) {
            CoverGrid(
                publications = shelved,
                viewModel = viewModel,
                // Hidden while a search or filter is running: the row is a shortcut to
                // what you were reading, and showing publications the query excluded
                // reads as a bug. Hidden while picking as well: a cover that opened one
                // mid-selection would throw away everything the reader had chosen.
                continueReading = if (narrowing) emptyList() else continueReading,
                sections = sections,
                seriesRows = rows.series,
                onOpenSeries = { onOpenSeries(it.name) },
                onBrowse = onMoreFrom, sources = sources,
                onOpen = onOpenPage,
                onResume = resume,
                actions = actions,
                selection = selection.ids.takeIf { selection.isActive },
                onToggle = { onSelectionChange(selection.toggle(it.id)) },
                rail = rail,
            )
        } else {
            CoverList(
                publications = shelved,
                viewModel = viewModel,
                onBrowse = onMoreFrom, sources = sources,
                onOpen = onOpenPage,
                selection = selection.ids.takeIf { selection.isActive },
                onToggle = { onSelectionChange(selection.toggle(it.id)) },
                actions = actions,
                groups = groups,
                // Cut with one column, so the list divides a shelf the grid leaves whole.
                sections = sections,
                // The same rows and the same series map the grid takes. The list used to
                // take the collapsed rows and know nothing about series, so a row standing
                // for one opened its first issue and the rest were unreachable here.
                seriesRows = rows.series,
                onOpenSeries = { onOpenSeries(it.name) },
                rail = rail,
            )
        }
    }
}

@Preview(name = "Empty library — dark")
@Composable
private fun LibraryScreenEmptyPreview() {
    StoryArcTheme(useDynamicColor = false) { LibraryScreen() }
}
