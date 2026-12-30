package app.storyarc

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.lifecycleScope
import app.storyarc.core.designsystem.back.PredictiveBack
import app.storyarc.core.designsystem.back.PredictiveBackHost
import app.storyarc.core.designsystem.navigation.AdaptiveNavigationShell
import app.storyarc.core.designsystem.navigation.CompactPlayerBar
import app.storyarc.core.designsystem.navigation.CompactPlayerLabels
import app.storyarc.core.designsystem.navigation.NavigationEntry
import app.storyarc.core.designsystem.navigation.RailMenuLabels
import app.storyarc.core.model.AppSettings
import app.storyarc.core.model.Publication
import app.storyarc.core.model.PublicationFormat
import app.storyarc.core.model.QuickActionRequest
import app.storyarc.core.model.SourceConnectionState
import app.storyarc.core.persistence.RemovedDownload
import app.storyarc.core.playback.PlaybackHost
import app.storyarc.feature.epubreader.EXTRA_RESULT_NEXT_ID
import app.storyarc.feature.epubreader.EpubReaderActivity
import app.storyarc.feature.epubreader.offeringNext
import app.storyarc.feature.library.CataloguePage
import app.storyarc.feature.library.AudiobookshelfLevel
import app.storyarc.feature.library.AudiobookshelfSourcePage
import app.storyarc.feature.library.KavitaLevel
import app.storyarc.feature.library.KavitaMarkRefusedDialog
import app.storyarc.feature.library.LocalActivity
import app.storyarc.feature.library.KavitaPage
import app.storyarc.feature.library.KomgaLevel
import app.storyarc.feature.library.KomgaSourcePage
import app.storyarc.feature.library.LibraryViewModel
import app.storyarc.feature.library.LocalActivity
import app.storyarc.feature.library.SmbPage
import app.storyarc.feature.library.WebDavPage
import app.storyarc.feature.library.offeredNext
import app.storyarc.feature.settings.BuildInfo
import app.storyarc.feature.settings.WhatsNew
import app.storyarc.feature.settings.WhatsNewRelease
import app.storyarc.feature.settings.WhatsNewSheet
import app.storyarc.feature.settings.WhatsNewStore
import app.storyarc.navigation.AppDestination
import app.storyarc.navigation.AppNavigation
import app.storyarc.navigation.AppSheet
import app.storyarc.navigation.Screen
import kotlinx.coroutines.launch

/**
 * The frame the whole app draws inside.
 *
 * Three destinations in Material's own adaptive navigation, one typed stack of screens per
 * destination, and **one** back rule. What this replaces was a chain of fourteen booleans
 * and nullables in which each branch installed its own `BackHandler` — so "what does back
 * do" had fourteen answers that had to agree, and a rail whose selected item was re-derived
 * from whichever of four nullables happened to be set.
 *
 * **Search is the fourth destination**, and this comment used to say the opposite: that
 * Material ranks a search bar above a search destination and permits the destination only
 * for an app whose primary action is searching. Material does say that, and the judgement it
 * conditions is ours — StoryArc's publications arrive from a device, a folder, an OPDS
 * catalogue, a Kavita server and an SMB share, and no shelf shows all of them at once in a
 * way a reader can scan. Search is the only surface that spans the sources, so in this app it
 * is the way in rather than a filter. `quiet-shell-and-search`'s `design.md` sets the
 * argument out in full.
 */
@Composable
internal fun AppShell(
    activity: ComponentActivity,
    dependencies: AppDependencies,
    settings: AppSettings,
    onSettingsChange: (AppSettings) -> Unit,
    onResetSettings: () -> Unit,
    /** A file the system handed over, waiting for the composition to pick it up. */
    handedOver: MutableState<Uri?>,
    /** A quick action the launcher sent, waiting for the same. */
    quickAction: MutableState<QuickActionRequest?>,
) {
    var navigation by rememberSaveable(stateSaver = AppNavigation.Saver) {
        mutableStateOf(AppNavigation())
    }
    var sheet by remember { mutableStateOf<AppSheet?>(null) }

    // What changed in the version just installed, if this launch is the one that says so.
    //
    // `settings-and-about`: shown "once, after it has been updated", never on a first ever
    // launch, and never twice for one version. All three are `WhatsNew.onLaunch`'s answer,
    // and it is asked **inside `remember`'s initial value**: the version is recorded by the
    // same call that decides, so a reader who swipes the sheet away — or one who never sees
    // it because the version had nothing to say — is recorded either way. There is no path
    // through this that shows the screen without recording it, which is the requirement
    // stated as "the seen flag is written when the screen is shown, not when it is
    // dismissed".
    var whatsNew by remember {
        mutableStateOf<WhatsNewRelease?>(
            WhatsNew.onLaunch(
                installed = BuildInfo.version,
                store = WhatsNewStore.open(activity.applicationContext),
            ),
        )
    }
    var refusedFile by remember { mutableStateOf<OpenedFile.Outcome?>(null) }

    // Re-read on the way in, so a download made while browsing an online library is on this
    // screen rather than one launch behind it.
    val downloads = remember { mutableStateOf(dependencies.downloads.library()) }
    val removed = remember { mutableStateOf<RemovedDownload?>(null) }

    // Kept level with the one app-level queue for the life of the composition, not only at
    // the moments a screen happened to write back to it. `offline-downloads`' *Progress
    // never moves during a transfer*: the Downloads destination read this state once on
    // appearance and then only after a reorder, a retry or a removal, so a reader watching a
    // transfer run saw the row it started at until they left the screen and came back.
    LaunchedEffect(dependencies.queue) {
        dependencies.queue.library.collect { downloads.value = it }
    }

    // Held across every destination, not inside the library's: the reader's end screen asks
    // it what comes next in the series, and a model created inside one branch would not
    // exist to ask.
    val library = viewModel<LibraryViewModel>(
        factory = viewModelFactory {
            initializer {
                LibraryViewModel(
                    activity.application,
                    dependencies.progress,
                    dependencies.libraryPreferences,
                    dependencies.sources,
                    dependencies.shelves,
                    // One store, two readers of it: what was downloaded joins the one
                    // library rather than being reachable only by browsing back to the
                    // server it came from, and imported copies live beside it.
                    dependencies.downloads,
                    dependencies.scanJournal,
                    dependencies.kavitaCards,
                    // What lets the library ask a server for its publications rather than
                    // waiting to be browsed to. See LibraryViewModel.readServers.
                    dependencies.credentials,
                    downloadQueue = dependencies.queue,
                    pins = dependencies.pins,
                )
            }
        },
    )

    // The car shelf, kept level with the library. A scan, a finished download and a deletion
    // all move this list, and a head unit reads what was last written — see [CarShelf].
    //
    // 13.3: a second effect, not a second screen. `CarShelf.follow` never returns, so it owns
    // this `LaunchedEffect`'s own coroutine; `PlayingBook.watchCarStarts` is what notices a
    // car started a book through `PlaybackHost.attachCarStart` rather than through `play`
    // below, and gets its own so the first one still runs.
    LaunchedEffect(library) {
        launch {
            CarShelf.follow(
                context = activity.applicationContext,
                publications = library.publications,
                locate = library::location,
                progress = dependencies.progress,
            )
        }
        launch {
            PlayingBook.watchCarStarts(library.publications, dependencies.progress)
        }
        PlayingBook.afterSave = { id, record -> dependencies.audiobookshelf.saved(id, record) }
    }

    // Holds the launcher below until it exists — `host.open` is defined before the
    // launcher is, since the launcher's own result reopens through `host.open`. See the
    // assignment just after `host` for why this is a box rather than a forward reference.
    val epubLauncher = remember { mutableStateOf<ActivityResultLauncher<android.content.Intent>?>(null) }
    // What the EPUB reader was told to offer, so the choice it hands back opens that entry.
    val epubNext = remember { mutableStateOf<Publication?>(null) }
    // `library-sync` task 4.2: the book the EPUB activity holds, so its return can sync it.
    val epubOpen = remember { mutableStateOf<Publication?>(null) }

    val host = AppHost(
        activity = activity,
        dependencies = dependencies,
        library = library,
        downloads = downloads,
        removed = removed,
        navigate = { navigation = it(navigation) },
        open = { publication, path ->
            // `native-experience` asks for continuity. Android has no Handoff and there is
            // no backend to invent one with, so the honest mirror is to tell the system:
            // the entry is pushed *and* reported as used, which is what lets the launcher
            // rank it and the Assistant answer for it. Here rather than on a timer, because
            // opening a book is the event.
            HomeScreenActions.reportOpened(
                activity,
                publication,
                downloads.value.downloads.isNotEmpty(),
            )
            // Two readers and a player, chosen by what the publication *is* rather than by
            // a mode the reader picks. A reflowable book is laid out by a rendering engine
            // (ADR-0005); a comic is a list of images and needs none. A fixed-layout EPUB
            // is the third case and belongs with the comic reader.
            //
            // An audiobook is the fourth, and it takes no reader at all.
            // `publication-formats`: "it is recognised from its contents as an audiobook
            // and opens in the player rather than in a reader". The player is a
            // destination pushed onto this path, and the audio is the process's — so
            // leaving this screen does not stop it, which is the whole point of the
            // surface.
            val audiobook = OpenedAudiobook.of(publication, path, activity.contentResolver)
            if (audiobook != null) {
                // Through `PlayingBook` rather than straight at the host, because starting
                // a book is also the moment its recorded place is read back and the moment
                // the writer that keeps it is pointed at this publication.
                // A kept Audiobookshelf book asks its server first (a short wait); any other
                // book passes at once.
                activity.lifecycleScope.launch {
                    pullFromAudiobookshelf(library, dependencies, publication, path)
                    PlayingBook.play(
                        context = activity,
                        publication = publication,
                        book = audiobook,
                        store = dependencies.progress,
                        speeds = dependencies.playbackPreferences,
                        chapterWord = activity.getString(R.string.player_chapter_word),
                    )
                    navigation = navigation.push(Screen.Player)
                }
            } else if (publication.format == PublicationFormat.EPUB && !publication.isFixedLayout) {
                // `collections-and-reading-lists` tasks 7.2, 7.3 and 7.14: the reflowable
                // reader offers what comes next at the end, the way the paged reader's own
                // end screen does, and only an entry that choosing it can open.
                val next = library.offeredNext(publication).also { epubNext.value = it }
                val intent = EpubReaderActivity.intent(
                    activity,
                    path,
                    publication.displayTitle,
                    publication.series,
                    // Carries a Kavita server identifier when the browser recorded
                    // one, so a position this activity writes on leaving still
                    // finds the origin `kavita-server` remembers the chapter under.
                    publication.identity,
                ).offeringNext(next)
                epubOpen.value = publication
                epubLauncher.value?.launch(intent) ?: activity.startActivity(intent)
            } else {
                // Replaced rather than stacked when a reader is already open: the next
                // volume offered at the end of one would otherwise leave a pile of readers
                // behind a long series.
                val reader = Screen.Reader(publication, path)
                navigation = if (navigation.current is Screen.Reader) {
                    navigation.replace(reader)
                } else {
                    navigation.push(reader)
                }
            }
        },
        openPage = { publication -> navigation = navigation.openPage(publication) },
        browse = { source, term ->
            // One tap, three kinds of place, decided by what the source is. The reader
            // picked somewhere to browse, not a protocol.
            navigation = when {
                // A source that is not answering is not opened into a browser that will
                // fail: it would fetch, wait, and land on an empty list with nothing to say
                // why. `sources` promises "cached contents remain browsable", and for a
                // server there are none — saying so is the honest thing besides.
                source.state is SourceConnectionState.Unreachable ->
                    navigation.push(Screen.SourceAway(source))
                // `kavita-server`: a revoked key marks the source unauthorized "with an
                // explanation and an action to enter a new key". The key is still in the
                // keystore, so a page can be built, so without this the browser opened and
                // every request in it failed in silence.
                source.state is SourceConnectionState.Unauthorized ->
                    navigation.push(Screen.SourceRefused(source))
                else -> {
                    val credentials = dependencies.credentials
                    val page: Screen? =
                        CataloguePage.of(source, credentials)?.let { Screen.Catalogue(it) }
                            ?: KavitaPage.of(source, credentials)
                                ?.let { Screen.Kavita(it, KavitaLevel.Libraries, term) }
                            ?: KomgaSourcePage.of(source, credentials)
                                ?.let { Screen.Komga(it, KomgaLevel.Libraries) }
                            ?: AudiobookshelfSourcePage.of(source, credentials)
                                ?.let { Screen.Audiobookshelf(it, AudiobookshelfLevel.Libraries) }
                            ?: WebDavPage.of(source, credentials)?.let { Screen.WebDav(it) }
                            ?: SmbPage.of(source, credentials)?.let { Screen.Share(it) }
                    if (page == null) navigation else navigation.push(page)
                }
            }
        },
        sheet = { sheet = it },
        // Read when it is asked rather than captured now: the backoff loop asks each time it
        // comes round, and this host is rebuilt on every recomposition anyway.
        isReading = { navigation.current is Screen.Reader },
    )

    // `collections-and-reading-lists` task 7.2: the EPUB reader is a separate activity,
    // so the choice it hands back on the end-of-book offer opens through `openEntry`
    // here rather than inside the activity, which has no library of its own to ask.
    epubLauncher.value = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        epubOpen.value?.let(host::syncAfterLeaving)
        val nextId = result.data?.getStringExtra(EXTRA_RESULT_NEXT_ID)
            ?: return@rememberLauncherForActivityResult
        epubNext.value?.takeIf { it.id == nextId }?.let(host::openEntry)
    }

    LibrarySyncEffects(host, onSettingsChange)

    AppIntents(
        host = host,
        settings = settings,
        handedOver = handedOver,
        quickAction = quickAction,
        isReading = navigation.current is Screen.Reader,
        onRefusedFile = { refusedFile = it },
    )

    refusedFile?.let { outcome ->
        // Named, not swallowed. `local-library`: the app "names the format it detected and
        // states which formats it supports, rather than reporting a generic failure".
        RefusedFileDialog(outcome = outcome, onDismiss = { refusedFile = null })
    }

    // D2: a read mark the server cannot accept, said over the screen that made it.
    KavitaMarkRefusedDialog()

    // Task 4.4b: the picture the shade, the lock screen and a car display show, drawn when a
    // session starts and not only while the player screen is open. A book started from a car,
    // or left in the compact bar before the screen drew, had none. While the player is on
    // screen its own artwork sends the picture, so this stands down.
    if (navigation.current !is Screen.Player) {
        val following = PlayingBook.following.collectAsStateWithLifecycle().value
        SessionArtwork(
            publication = following,
            cover = library::cover,
            onArtwork = { picture -> following?.let { PlayingBook.artwork(activity, it.id, picture) } },
        )
    }

    CompositionLocalProvider(LocalActivity provides activityHost(host)) {
        AdaptiveNavigationShell(
            entries = AppDestination.entries.map { destination ->
                NavigationEntry(
                    label = stringResource(destination.label),
                    icon = destination.icon,
                    selected = navigation.destination == destination,
                    onSelect = { navigation = navigation.select(destination) },
                )
            },
            menu = RailMenuLabels(
                expand = stringResource(R.string.rail_expand),
                collapse = stringResource(R.string.rail_collapse),
            ),
            // Only the opened rail draws these. The library's own top bar carries Shelves and
            // Settings on a narrow window and deliberately drops both once the window is wide
            // enough for side navigation — so without them here, a tablet reader could reach
            // neither.
            secondaryEntries = listOf(
                NavigationEntry(
                    label = stringResource(R.string.destination_shelves),
                    icon = Icons.Filled.Inventory2,
                    // Library too, not only the shelf on top of it: `navigation-shell` asks
                    // that opening it "marks Library", and a reader on Home who opened Shelves
                    // used to see Home stay marked here while Shelves showed selected below it.
                    selected = navigation.destination == AppDestination.LIBRARY &&
                        navigation.current is Screen.Shelves,
                    onSelect = { navigation = navigation.openLibrarySection(Screen.Shelves) },
                ),
                NavigationEntry(
                    label = stringResource(R.string.destination_settings),
                    icon = Icons.Filled.Settings,
                    // Never selected: Settings is a screen the reader comes back from rather
                    // than a place they stay in, and an indicator left on it would be claiming
                    // the library was somewhere else.
                    selected = false,
                    onSelect = {
                        downloads.value = dependencies.downloads.library()
                        navigation = navigation.push(Screen.Settings())
                    },
                ),
            ),
            showsNavigation = navigation.showsNavigation,
            // The compact bar, above the navigation control and never in it.
            //
            // `audio-playback`: it "rests above the navigation control, naming the publication
            // and the chapter being spoken", it is "absent rather than present and empty" when
            // nothing plays, and it "does not steal focus when it appears, because a listener
            // who started a book and moved on did not ask to be taken back". The first two are
            // the null check below; the third is what *not* asking for focus is.
            //
            // Absent on the player itself: the bar's one action is to open the player, and a
            // way back to where you already are is a control that does nothing.
            aboveNavigation = {
                val playing = PlaybackHost.nowPlaying.collectAsStateWithLifecycle().value
                if (playing != null && navigation.current !is Screen.Player) {
                    CompactPlayerBar(
                        title = playing.title,
                        // Named the way the player's own list names it, so the bar and the
                        // screen it opens onto agree about which chapter this is — see
                        // [partName] for the resource an EPUB's contents did not name.
                        chapter = playing.chapter?.let { partName(it, playing.partIndex) },
                        isPlaying = playing.isPlaying,
                        // Through the current part, and null where nothing knows how long it
                        // is — `audio-playback` allows a position with no total and forbids
                        // inventing one, and a line drawn against a guess is inventing one.
                        // `offsetInPartMillis` names the unit the line divides by, which is the
                        // part's. A chaptered single file reported a whole-file time until the
                        // source converted, and the line sat full from the second chapter on.
                        progress = playing.statedPartDurationMillis
                            ?.takeIf { it > 0 }
                            ?.let { (playing.offsetInPartMillis.toFloat() / it).coerceIn(0f, 1f) },
                        labels = CompactPlayerLabels(
                            play = stringResource(R.string.player_play),
                            pause = stringResource(R.string.player_pause),
                            open = stringResource(R.string.player_open),
                        ),
                        onToggle = PlaybackHost::toggle,
                        onOpen = {
                            // One action back to the audio, and never a second copy of the
                            // screen: a listener who opens the player twice gets one.
                            if (navigation.current !is Screen.Player) {
                                navigation = navigation.push(Screen.Player)
                            }
                        },
                    )
                }
            },
        ) {
            // `native-experience` asks for predictive back, and the manifest opt-in is only the
            // half the system can do for itself: it draws the way out of the *app*. Everything
            // inside the app is this navigation value, so the preview of one of its screens
            // leaving is the app's own to draw — and until this host existed the handler below
            // was a plain `BackHandler` that reported only that the gesture had finished.
            //
            // Around the navigation area rather than around the whole shell, because back never
            // takes the navigation control away: it pops a screen off the current destination's
            // path, or returns to the destination the app opens on. The screen is what leaves;
            // the bar or the rail is what stays, and shrinking it with the screen would preview
            // an exit that is not going to happen.
            //
            // Settings keeps its own host inside this one. The composition local is static, so
            // the innermost host owns the handlers below it and each transform is applied
            // exactly once — nesting is the arrangement, not a conflict.
            PredictiveBackHost {
                // The one back rule. Registered before the content so that a modal or a screen
                // with its own handler wins over it, which is what those handlers are for;
                // everything else falls through to here.
                PredictiveBack(enabled = navigation.canGoBack) { navigation = navigation.back() }

                // One column, or a shelf and a page side by side where the window has room for
                // both. Which of the two is derived from this same navigation — see `AppPanes`.
                AppContent(
                    host = host,
                    navigation = navigation,
                    settings = settings,
                    onSettingsChange = onSettingsChange,
                    onResetSettings = onResetSettings,
                )
            }
        }
    }

    AppSheets(host = host, sheet = sheet)

    // Over whatever the reader landed on, and never blocking: one action dismisses it, the
    // scrim dismisses it, and back dismisses it. Nothing waits on it and nothing is lost by
    // ignoring it. A `ModalBottomSheet` rather than a full-screen dialog — see
    // `WhatsNewSheet`, which carries Material's own reason and the tablet it turns on.
    whatsNew?.let { release ->
        WhatsNewSheet(release = release, onDismiss = { whatsNew = null })
    }
}

/** What the navigation control calls each destination. Never an icon alone. */
private val AppDestination.label: Int
    get() = when (this) {
        AppDestination.HOME -> R.string.destination_home
        AppDestination.LIBRARY -> R.string.destination_library
        AppDestination.DOWNLOADS -> R.string.destination_downloads
        AppDestination.SEARCH -> R.string.destination_search
    }

private val AppDestination.icon: ImageVector
    get() = when (this) {
        AppDestination.HOME -> Icons.Filled.Home
        AppDestination.LIBRARY -> Icons.AutoMirrored.Filled.MenuBook
        AppDestination.DOWNLOADS -> Icons.Filled.Download
        AppDestination.SEARCH -> Icons.Filled.Search
    }
