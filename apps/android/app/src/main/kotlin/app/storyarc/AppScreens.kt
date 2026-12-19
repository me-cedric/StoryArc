package app.storyarc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.storyarc.core.format.PublicationAccess
import app.storyarc.core.model.AppSettings
import app.storyarc.core.model.Download
import app.storyarc.core.model.Publication
import app.storyarc.core.playback.PlaybackHost
import app.storyarc.core.playback.PlaybackPosition
import app.storyarc.feature.library.AudiobookPart
import app.storyarc.feature.library.CatalogueBrowser
import app.storyarc.feature.library.CatalogueBrowserScreen
import app.storyarc.feature.library.CatalogueDetailScreen
import app.storyarc.feature.library.CataloguePage
import app.storyarc.feature.library.CollectionDetailScreen
import app.storyarc.feature.library.enqueueKavitaChapter
import app.storyarc.feature.library.KavitaBrowserScreen
import app.storyarc.feature.library.KavitaCollectionScreen
import app.storyarc.feature.library.KavitaLevel
import app.storyarc.feature.library.KavitaListScreen
import app.storyarc.feature.library.SeriesShelfScreen
import app.storyarc.feature.library.KavitaPage
import app.storyarc.core.audiobookshelf.AudiobookshelfClient
import app.storyarc.feature.library.AudiobookshelfBrowserScreen
import app.storyarc.feature.library.KomgaBrowserScreen
import app.storyarc.feature.library.kavitaKeepRoute
import app.storyarc.feature.library.offeredNext
import app.storyarc.feature.library.ListPromoter
import app.storyarc.feature.library.OfflineSourceScreen
import app.storyarc.feature.library.PublicationDetailScreen
import app.storyarc.feature.library.ReadingListDetailScreen
import app.storyarc.feature.library.ServerShelf
import app.storyarc.feature.library.ShelvesScreen
import app.storyarc.feature.library.SmbBrowserScreen
import app.storyarc.feature.library.WebDavBrowserScreen
import app.storyarc.feature.library.SourceShelfScreen
import app.storyarc.feature.library.UnauthorizedSourceScreen
import app.storyarc.feature.library.promote
import app.storyarc.feature.library.promotionOf
import app.storyarc.feature.library.removeAfterFinishing
import app.storyarc.feature.library.signInWasRefused
import app.storyarc.feature.library.testSource
import app.storyarc.core.model.SourceConnectionState
import app.storyarc.feature.library.withdrawList
import app.storyarc.navigation.AppSheet
import app.storyarc.navigation.Screen
import kotlinx.coroutines.launch

/**
 * The screen on top of the current destination's path.
 *
 * One `when` over a sealed type, exhaustive by construction, with no `BackHandler` anywhere
 * in it: back is [app.storyarc.navigation.AppNavigation.back]'s answer alone, and every
 * screen's own back control is the same single call. That is the whole point of the
 * rewrite — a fifteenth screen cannot forget to answer a gesture it is never asked about.
 */
@Composable
internal fun HostedScreen(
    host: AppHost,
    screen: Screen,
    settings: AppSettings,
    onSettingsChange: (AppSettings) -> Unit,
    onResetSettings: () -> Unit,
    /**
     * Whether this screen is the detail half of two panes, with the shelf permanently
     * beside it.
     *
     * It changes one thing: a screen drawn this way carries no back affordance, because
     * there is nowhere to go back *to* — the list it would return to has never left the
     * window. Material's own `ListDetailPaneScaffold` hides it for the same reason;
     * [app.storyarc.AppContent] composes the two panes by hand, so the rule has to be
     * carried rather than inherited.
     *
     * Back itself still works. The gesture, and the pane's own "this is gone" screen, both
     * go through [app.storyarc.navigation.AppNavigation.back] as they always did — what is
     * gone is a button that looked like an exit from a screen nobody entered.
     */
    isBesideList: Boolean = false,
) {
    val dependencies = host.dependencies
    // Every screen's own back control is the same call the system gesture makes. Not "the
    // same behaviour" — the same rule, so the two cannot drift apart.
    val back = { host.navigate { back() } }
    // **Where `host.openPage` is not used, and why.** `publication-detail` puts a page
    // behind a cover "in the library, in a shelf, in search results or in a collection" —
    // the four surfaces that show the reader's own library. The three browse screens below
    // (a catalogue, a Kavita server, a shared folder) show somebody else's, and the
    // publication they hand over is built on the spot from the file they just fetched
    // rather than taken from the library. `PublicationDetailScreen` cannot place such a
    // publication — its own guard draws "this is gone" for anything the library does not
    // hold — so routing them here would put every remote book behind a page saying it does
    // not exist. Those paths keep their own detail screens, which `opds-catalog` and
    // `kavita-server` own, and open the book directly.
    when (screen) {
        is Screen.Catalogue -> CatalogueScreen(host, screen)

        is Screen.Kavita -> KavitaBrowserScreen(
            title = screen.page.title,
            address = screen.page.address,
            sourceId = screen.page.id,
            store = dependencies.kavitaProgress,
            progress = dependencies.progress,
            lists = host.library.serverLists.collectAsStateWithLifecycle().value,
            // This source's own rows, and no other's: a chapter id belongs to one server.
            publications = host.library.publications.collectAsStateWithLifecycle().value
                .filter { it.sourceId?.toString() == screen.page.id },
            level = screen.level,
            // Each level is its own step on the path, so back walks chapters → series →
            // libraries → out, rather than leaving the server from whatever depth.
            onLevel = { level -> host.navigate { push(screen.copy(level = level)) } },
            searching = screen.search,
            queue = dependencies.queue,
            onOpen = host.open,
            onBack = back,
        )

        is Screen.Komga -> KomgaBrowserScreen(
            page = screen.page,
            store = dependencies.komgaProgress,
            progress = dependencies.progress,
            queue = dependencies.queue,
            level = screen.level,
            onLevel = { level -> host.navigate { push(screen.copy(level = level)) } },
            onOpen = host.open,
            onBack = back,
        )

        is Screen.Audiobookshelf -> AudiobookshelfBrowserScreen(
            page = screen.page,
            progress = dependencies.progress,
            queue = dependencies.queue,
            session = dependencies.audiobookshelf,
            client = remember(dependencies.pins) { AudiobookshelfClient(dependencies.pins) },
            level = screen.level,
            onLevel = { level -> host.navigate { push(screen.copy(level = level)) } },
            onOpen = host.open,
            onBack = back,
        )

        is Screen.Share -> SmbBrowserScreen(
            title = screen.page.title,
            address = screen.page.address,
            path = screen.folder ?: screen.page.address.path,
            onEnter = { folder -> host.navigate { push(screen.copy(folder = folder)) } },
            onOpen = { publication, path -> host.open(screen.page.filing(publication), path) },
            onBack = back,
        )

        is Screen.WebDav -> WebDavBrowserScreen(
            page = screen.page,
            path = screen.folder ?: screen.page.address.rootPath,
            pins = dependencies.pins,
            onEnter = { folder -> host.navigate { push(screen.copy(folder = folder)) } },
            onOpen = { publication, url -> host.open(publication, url) },
            onBack = back,
        )

        is Screen.SourceAway -> {
            val registry by host.library.registry.collectAsStateWithLifecycle()
            val state = registry[screen.source.id]?.state
            var hasAsked by remember(screen.source.id) { mutableStateOf(false) }
            // Leave only on a connected answer; otherwise stay on the grey screen.
            LaunchedEffect(state, hasAsked) {
                if (hasAsked && state is SourceConnectionState.Connected) back()
            }
            OfflineSourceScreen(
                name = screen.source.displayName,
                isRetrying = hasAsked && state is SourceConnectionState.Connecting,
                onRetry = {
                    hasAsked = true
                    host.library.testSource(screen.source, dependencies.credentials, dependencies.pins)
                },
                onBack = back,
            )
        }

        is Screen.SourceRefused -> UnauthorizedSourceScreen(
            name = screen.source.displayName,
            isRefused = screen.source.signInWasRefused(),
            onBack = back,
            onReconnect = { host.sheet(AppSheet.Reconnect(screen.source)) },
        )

        Screen.Shelves -> {
            val registry by host.library.registry.collectAsStateWithLifecycle()
            ShelvesScreen(
                viewModel = host.library,
                onOpenCollection = { id -> host.navigate { push(Screen.Collection(id)) } },
                onOpenList = { id -> host.navigate { push(Screen.ReadingList(id)) } },
                onBack = back,
                // Where a pin is written down. The same store the library's own axis and
                // filters use, so one launch reads one file -- see `LibraryPreferences`.
                preferences = dependencies.libraryPreferences,
                servers = registry.sources.mapNotNull {
                    KavitaPage.of(it, dependencies.credentials)
                },
                onOpenServerCollection = { server, id, title ->
                    host.navigate {
                        push(Screen.ServerShelfPage(ServerShelf(server, id, title, isList = false)))
                    }
                },
                onOpenServerList = { server, id, title ->
                    host.navigate {
                        push(Screen.ServerShelfPage(ServerShelf(server, id, title, isList = true)))
                    }
                },
            )
        }

        is Screen.Collection -> CollectionDetailScreen(
            viewModel = host.library,
            id = screen.id,
            onOpen = host.openPage,
            onBack = back,
            onMark = { publication, isRead -> host.mark(publication, isRead) },
        )

        is Screen.ReadingList -> ReadingListDetailScreen(
            viewModel = host.library,
            id = screen.id,
            onOpen = host.openPage,
            onBack = back,
            onMark = { publication, isRead -> host.mark(publication, isRead) },
            // `collections-and-reading-lists` offers to copy a local list onto a server.
            // The secrets a server asks for are the app layer's, so what the screen gets is
            // what it can call.
            promoter = ListPromoter(
                plan = { list, server -> promotionOf(list, server, dependencies.kavitaProgress) },
                copy = { list, server -> promote(list, server, dependencies.kavitaProgress) },
                withdraw = { sourceId, listId ->
                    host.library.withdrawList(sourceId, listId, dependencies.credentials)
                },
            ),
        )

        is Screen.SeriesShelf -> SeriesShelfScreen(
            name = screen.name,
            viewModel = host.library,
            onOpen = host.openPage,
            onBack = back,
            onMark = { publication, isRead -> host.mark(publication, isRead) },
        )

        is Screen.SourceShelf -> SourceShelfScreen(
            sourceId = screen.id,
            title = screen.title,
            viewModel = host.library,
            onOpen = host.openPage,
            onOpenSeries = { host.navigate { push(Screen.SeriesShelf(it)) } },
            onBack = back,
            onMark = { publication, isRead -> host.mark(publication, isRead) },
        )

        is Screen.ServerShelfPage -> if (screen.shelf.isList) {
            KavitaListScreen(
                server = screen.shelf.server,
                listId = screen.shelf.id,
                title = screen.shelf.title,
                onOpen = host.open,
                onBack = back,
                progress = dependencies.progress,
                queue = dependencies.queue,
            )
        } else {
            KavitaCollectionScreen(
                server = screen.shelf.server,
                collectionId = screen.shelf.id,
                title = screen.shelf.title,
                onOpenSeries = { series ->
                    // Into the server browser, at that series: a collection is a way in,
                    // not a separate place to read from — so it takes the shelf's place on
                    // the path rather than stacking on top of it.
                    host.navigate {
                        replace(Screen.Kavita(screen.shelf.server, KavitaLevel.Chapters(series)))
                    }
                },
                onBack = back,
                queue = dependencies.queue,
            )
        }

        is Screen.Settings -> SettingsHost(
            host = host,
            screen = screen,
            settings = settings,
            onSettingsChange = onSettingsChange,
            onResetSettings = onResetSettings,
            onClose = back,
        )

        is Screen.PublicationPage -> PublicationPage(
            host = host,
            screen = screen,
            isBesideList = isBesideList,
        )

        is Screen.Reader -> ReaderHost(host = host, screen = screen, onClose = back)

        // The one session, drawn. What is playing is `PlaybackHost`'s, so this screen holds
        // no copy of it — a second answer to "what is playing" is how a full player and the
        // compact bar three dp below it come to disagree.
        //
        // Null while nothing plays, which is reachable: a listener who opened the player and
        // let the book run out is standing on a screen with nothing to draw. Back, once, and
        // they are where they were. Not a `LaunchedEffect` popping it out from under them —
        // a screen that navigates on its own is the fifteenth answer to the back question
        // this app spent a rewrite reducing to one.
        is Screen.Player -> {
            val playing = PlaybackHost.nowPlaying.collectAsStateWithLifecycle().value
            // The library's half of what is playing: the publication behind the id, for the
            // cover and the format. Matched against the session's own id rather than trusted,
            // so a book the system resumed on its own is drawn coverless rather than under
            // the cover of whatever this app started last.
            val following = PlayingBook.following.collectAsStateWithLifecycle().value
            if (playing == null) {
                // `collections-and-reading-lists` task 7.2: the end of an audiobook
                // offers what comes next, read from the book `PlayingBook` kept past
                // its own teardown.
                val lastPlayed = PlayingBook.lastPlayed.collectAsStateWithLifecycle().value
                // And how much of that book could not be played, which only counts for the
                // book the screen is about: a count left by an earlier one is not this one's.
                val ended = PlaybackHost.ended.collectAsStateWithLifecycle().value
                // Owner answer O21: a last part that failed is not a finished book, so the
                // listener is asked. Only for the book this screen is about.
                val damaged = PlayingBook.damagedEnd.collectAsStateWithLifecycle().value
                    ?.takeIf { it.publication.id == lastPlayed?.id }
                PlayerFinishedScreen(
                    onBack = back,
                    next = lastPlayed?.let { host.library.offeredNext(it) },
                    onOpenNext = host::openEntry,
                    unplayedParts = ended?.takeIf { it.publicationId == lastPlayed?.id }?.unplayedParts ?: 0,
                    onMarkFinished = PlayingBook::markDamagedEndFinished.takeIf { damaged != null },
                    markedFinished = damaged?.marked == true,
                )
            } else {
                val publications = host.library.publications.collectAsStateWithLifecycle().value
                PlayerScreen(
                    playing = playing,
                    onToggle = PlaybackHost::toggle,
                    onSkip = PlaybackHost::skip,
                    onSeek = PlaybackHost::seek,
                    onSeekSettled = PlaybackHost::recordReached,
                    onChooseChapter = PlaybackHost::seekToPart,
                    onSpeed = PlayingBook::setSpeed,
                    sleep = PlaybackHost.sleep.collectAsStateWithLifecycle().value,
                    onSleep = PlaybackHost::setSleepTimer,
                    onBack = back,
                    publication = playedPublication(playing, following, publications),
                    // The same cache every shelf reads, so a cover the library has drawn
                    // once is not decoded a second time for the player.
                    cover = host.library::cover,
                    // What the player drew, to the lock screen and the shade — the same
                    // picture, not a second treatment.
                    onArtwork = { picture ->
                        PlayingBook.artwork(host.activity, playing.publicationId, picture)
                    },
                )
            }
        }
    }
}

/**
 * The seam, wired to the rest of the app.
 *
 * The screen is deliberately ignorant of how a publication is fetched or opened — a feature
 * module never depends on another feature module, and this is the layer that knows a reader,
 * a download store and a keystore exist. What it hands down is four verbs and two facts.
 *
 * Download is offered only where the app can actually perform one, and there are two disjoint
 * routes because there are two kinds of publication with no copy here. A row with a **remote
 * location** the app can read -- a share, since `smb` is the only scheme `PublicationAccess`
 * has a reader for -- is copied by [keepForOffline]. A row with **no location at all**, which
 * is every catalogue row, is fetched by the download queue handed down beside its catalogue
 * page; `DownloadQueue` transfers with `OpdsClient` and so cannot carry the first kind, and
 * `keepForOffline` reads a whole file into memory in one call and so must not carry the second.
 * `publication-detail` asks for an action that does not apply to be "absent, not shown disabled
 * without explanation", so a publication with neither route gets `null` rather than a greyed
 * row.
 */
@Composable
private fun PublicationPage(
    host: AppHost,
    screen: Screen.PublicationPage,
    isBesideList: Boolean,
) {
    val dependencies = host.dependencies
    val publication = screen.publication
    val downloads by host.downloads
    val scope = rememberCoroutineScope()
    // A Komga keep leaves its record under the queue's own id, which is where a failure is read.
    val record = downloads[publication.id]
        ?: host.library.serverBookRecordId(publication)?.let { downloads[it] }
    val isDownloaded = record?.state == Download.State.Finished
    // A file in a folder the reader gave the app is already here; only a publication that
    // came from somewhere else has to be fetched to be on the device.
    val location = host.library.location(publication)
    val isRemote = location != null && PublicationAccess.isRemote(location)
    val isOnDevice = isDownloaded || (location != null && !isRemote)

    // **The copy route for a row with no location at all, which is every OPDS row.**
    // `OpdsContributor` files such a row under a server identifier and keeps no acquisition
    // URL -- one can carry a key in its query, and `sources` forbids a cached catalogue
    // holding a credential -- so the address is asked for again from the page the app already
    // builds to browse the same catalogue. Null for every other kind of source, and the screen
    // then offers no queued copy.
    val registry by host.library.registry.collectAsStateWithLifecycle()
    val catalogue = remember(publication.sourceId, registry) {
        publication.sourceId?.let { registry[it] }
            ?.let { CataloguePage.of(it, dependencies.credentials) }
    }
    // Remembered as `catalogue` is: the route reads the keystore, and the page redraws on
    // every download tick.
    val canKeepKavita = remember(publication.id, registry) {
        kavitaKeepRoute(publication, registry, dependencies.kavitaProgress, dependencies.credentials) != null
    }

    val canKeepServerBook = remember(publication.id, registry) { host.library.canKeepServerBook(publication) }

    // The audio half of the page, and the four scenarios nothing could reach while this was
    // left at its defaults: the list, the marks on it, the chapter the action names, and the
    // duration a single-part book states instead of a list.
    val playing = PlaybackHost.nowPlaying.collectAsStateWithLifecycle().value
    var chapters by remember(publication.id) { mutableStateOf(emptyList<AudiobookPart>()) }
    LaunchedEffect(publication.id, location, playing?.parts) {
        chapters = ListenedChapters.of(
            publication = publication,
            path = location,
            context = host.activity,
            playing = playing,
            chapterWord = host.activity.getString(R.string.player_chapter_word),
        )
    }
    // **The saved part comes from the progress store, which is the only place that holds one
    // per publication.** It used to come from `PlaybackMemory`, which remembers the last book
    // and nothing else, so every other started audiobook drew an unmarked list while the
    // store held its position — and the primary action, which reads the store, named a
    // chapter the marks disagreed with. `ListenedPosition.resume` is that same reader, so the
    // button and the marks now answer from one rule: null for a book nobody started, null for
    // a finished one the reader means to hear again, and null for a page or a reflowable
    // position, because a comic read to page nine says nothing about a part index.
    // **Keyed on the session as well as the publication.** `PlaybackCentre` clears
    // `nowPlaying` after it writes the position, so a listener who plays this book and stops
    // without leaving the page loses the live part and falls back to what the store said
    // *before* playback. Reading again when the session changes is what keeps the mark and the
    // store agreeing, which is the whole point of reading the store here.
    // **The whole position, not only the part.** `audio-playback` asks the chapter in
    // progress to state "how much of itself is left", and the offset this used to throw away
    // is the only thing that says how much. A book nobody is playing has no session to read
    // it from, so the store's own offset is what the page states.
    // **The finished flag travels beside it**, because a finished publication resumes from
    // its start: `ListenedPosition.resume` answers null for one, so `stoppedIn` alone marked
    // every chapter of a book heard to the end as unplayed.
    var saved by remember(publication.id) { mutableStateOf<PlaybackPosition?>(null) }
    var isFinished by remember(publication.id) { mutableStateOf(false) }
    LaunchedEffect(publication.id, playing) {
        // Not `record`: that name is the download record twenty lines up.
        val listened = host.dependencies.progress.progress(publication.identity)
        val finished = listened?.isFinished == true
        isFinished = finished
        saved = ListenedPosition.resume(listened?.position, finished)
    }
    // The choice between the live session and the store is `ListenedPosition.placeOf`'s, and
    // so is the unit the offset arrives in. Both were three expressions here, which no test
    // could reach: a verifier replaced the offset with `0L` and every module still reported
    // BUILD SUCCESSFUL, because `PublicationChaptersTest` composes the pane and passes its
    // own. See `ListenedPositionTest`.
    val place = ListenedPosition.placeOf(
        publicationId = publication.id,
        playing = playing,
        saved = saved,
    )

    PublicationDetailScreen(
        publication = publication,
        viewModel = host.library,
        isOnDevice = isOnDevice,
        isBesideList = isBesideList,
        transfer = record,
        page = catalogue,
        queue = catalogue?.let { dependencies.queue },
        pins = dependencies.pins,
        chapters = chapters,
        stoppedIn = place.partIndex,
        offsetMillis = place.offsetInChapterMillis,
        isFinished = isFinished,
        // A different verb from `onRead`, which resumes. The chosen chapter is where the
        // audio starts, and the saved place is left alone until the audio moves past it.
        onListenFrom = { index ->
            val path = location ?: return@PublicationDetailScreen
            host.listenFrom(publication, path, index)
        },
        onRead = { chosen, address ->
            // The page has already decided where this opens -- a copy it holds, the library's
            // location, or the address a running transfer is fetching, which
            // `offline-downloads` asks to be readable before the bytes land. Asking again here
            // is how the two came to disagree: `location` answers nothing for a catalogue row
            // until a scan folds the file in.
            host.open(chosen, address ?: return@PublicationDetailScreen)
        },
        // A cover leads to a page, and a page's series shelf leads to more pages. The same
        // verb every other cover in the app takes, so the guard against pushing a second
        // copy of the page the reader is already on applies here too.
        onOpenPage = host.openPage,
        onMark = { chosen, isRead -> host.mark(chosen, isRead) },
        // **A third route, for the row neither of the other two reaches.** `kavita-server`'s
        // *Keeping a chapter on the device*: a library row built from a browse that never
        // opened or kept it has no location for the route below and no catalogue entry for
        // this one's own sibling (`page`/`queue`, which answers only for an OPDS source) --
        // so the page offered nothing at all. `kavitaKeepRoute` is the one question that
        // decides whether this control exists; `enqueueKavitaChapter` is the one place that
        // asks the server.
        onCopyFromLocation = if (isRemote && !isDownloaded) {
            {
                scope.launch {
                    keepForOffline(host.dependencies.queue, host.dependencies.downloads, publication, location)
                    host.downloads.value = host.dependencies.queue.library.value
                }
            }
        } else if (!isDownloaded && canKeepKavita) {
            {
                scope.launch {
                    enqueueKavitaChapter(
                        host.activity,
                        publication,
                        registry,
                        dependencies.kavitaProgress,
                        dependencies.credentials,
                        dependencies.queue,
                    )
                    host.downloads.value = dependencies.queue.library.value
                }
            }
        } else if (!isDownloaded && canKeepServerBook) {
            // A Komga or Audiobookshelf book the library only lists: the same Download a chapter gets.
            {
                scope.launch {
                    host.library.keepServerBook(publication)
                    host.downloads.value = dependencies.queue.library.value
                }
            }
        } else {
            null
        },
        // Reversible, through the same helper the finished-publication sweep uses: the
        // bytes are moved aside rather than deleted, and the Downloads destination's undo
        // banner is already watching `host.removed` for exactly this.
        onRemoveDownload = if (isDownloaded) {
            {
                scope.launch {
                    // Through the app-level queue, the only writer of the download store.
                    val queue = host.dependencies.queue
                    queue.removeAfterFinishing(publication.id)?.let { removal ->
                        host.downloads.value = queue.library.value
                        host.removed.value = removal
                    }
                }
            }
        } else {
            null
        },
        onBack = { host.navigate { back() } },
    )
}

/**
 * Marking read or unread. The app layer owns the secrets a server may ask for, so a screen
 * reports the reader's choice and this is what can carry it across.
 */
internal fun AppHost.mark(publication: Publication, isRead: Boolean) {
    library.mark(publication, isRead, dependencies.kavitaProgress, dependencies.credentials)
}

/**
 * A chapter was chosen on a publication's page.
 *
 * The same door `AppHost.open` uses, with one difference: the audio starts at the chosen part
 * instead of where the listener left off. `audio-playback` asks for both verbs, and for the
 * page to leave the saved position alone — which it does, because nothing here writes one.
 */
internal fun AppHost.listenFrom(publication: Publication, path: String, partIndex: Int) {
    val audiobook = OpenedAudiobook.of(publication, path, activity.contentResolver) ?: return
    activity.lifecycleScope.launch {
        pullFromAudiobookshelf(library, dependencies, publication, path)
        PlayingBook.play(
            context = activity,
            publication = publication,
            book = audiobook,
            store = dependencies.progress,
            speeds = dependencies.playbackPreferences,
            chapterWord = activity.getString(R.string.player_chapter_word),
            from = PlaybackPosition(partIndex = partIndex, offsetMillis = 0),
        )
        navigate { push(Screen.Player) }
    }
}

/**
 * A page of an online library, and the publication chosen from it.
 *
 * The browser is remembered on the page's address and the chosen publication rides on the
 * same screen value — so opening one and closing it again returns to a page that still holds
 * its entries and its scroll, without a second HTTP client being built for the same
 * catalogue.
 *
 * **The queue is not remembered here, and that is a fix rather than a tidy-up.** It used to be
 * built with `remember(page.url)`, so entering a section built a second queue over the one
 * download store while the first one's transfers were still running — and a queue reclaims
 * every download the store calls running when it is built (`DownloadLibrary.reclaiming`), so
 * the second one re-queued a row the first was in the middle of fetching. Both then drove one
 * foreground service whose count reaches zero for whichever of them finishes first. One queue
 * per source, owned by [AppDependencies], is the answer, and it is also what lets a transfer
 * outlive the page the reader started it from.
 */
@Composable
private fun CatalogueScreen(host: AppHost, screen: Screen.Catalogue) {
    val page: CataloguePage = screen.page
    val dependencies = host.dependencies
    val context = host.activity.applicationContext
    // Keyed on the address so entering a section builds a fresh browser rather than showing
    // the previous page's entries.
    val browser = remember(page.url) {
        CatalogueBrowser(context, page.title, page.url, page.credential, dependencies.pins, page.origin)
    }
    val queue = dependencies.queue
    val entry = screen.entry
    if (entry != null) {
        CatalogueDetailScreen(
            entry = entry,
            credential = page.credential,
            client = browser.client,
            queue = queue,
            sourceId = page.sourceId,
            // The same door a local publication goes through. A book fetched from an online
            // library is a book.
            onOpen = host.open,
            onBack = { host.navigate { back() } },
        )
    } else {
        CatalogueBrowserScreen(
            browser = browser,
            queue = queue,
            sourceId = page.sourceId,
            onEnter = { title, url ->
                // The origin travels down, not the section's own address: a section URL is
                // one the server chose.
                host.navigate {
                    push(
                        Screen.Catalogue(
                            CataloguePage(title, url, page.credential, page.origin, page.sourceId),
                        ),
                    )
                }
            },
            // Replaced rather than pushed: the chosen publication is a state of this page,
            // not a position of its own. `Screen.Catalogue.previous` is what makes back out
            // of it land here, with the browser still holding its entries.
            onSelect = { chosen -> host.navigate { replace(screen.copy(entry = chosen)) } },
            onBack = { host.navigate { back() } },
        )
    }
}
