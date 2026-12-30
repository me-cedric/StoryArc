package app.storyarc

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.storyarc.core.kavita.KavitaClient
import app.storyarc.core.model.CompositeCover
import app.storyarc.core.model.LibraryQuery
import app.storyarc.core.model.LibrarySort
import app.storyarc.core.model.PinnedShelves
import app.storyarc.core.model.Publication
import app.storyarc.core.model.ReadState
import app.storyarc.core.model.ReadingProgress
import app.storyarc.core.model.RememberedShelf
import app.storyarc.core.model.RememberedShelfKind
import app.storyarc.core.persistence.ShelfEditStore
import app.storyarc.feature.library.AddToShelfSheet
import app.storyarc.feature.library.DownloadOffer
import app.storyarc.feature.library.HomePublicationActions
import app.storyarc.feature.library.HomeScreen
import app.storyarc.feature.library.HomeSection
import app.storyarc.feature.library.HomeShelfArtworkOutcome
import app.storyarc.feature.library.HomeShelfCoverPlan
import app.storyarc.feature.library.HomeShelfDestination
import app.storyarc.feature.library.HomeShelfIndex
import app.storyarc.feature.library.HomeShelfListing
import app.storyarc.feature.library.HomeShelfSummary
import app.storyarc.feature.library.HomeShelves
import app.storyarc.feature.library.HomeSurface
import app.storyarc.feature.library.HOME_SHELF_SOLE_COVER_KEY
import app.storyarc.feature.library.KavitaPage
import app.storyarc.feature.library.PublicationActionFacts
import app.storyarc.feature.library.PublicationActions
import app.storyarc.feature.library.RestartConfirmation
import app.storyarc.feature.library.RestartOffer
import app.storyarc.feature.library.ServerShelf
import app.storyarc.feature.library.addFolder
import app.storyarc.feature.library.counted
import app.storyarc.feature.library.importFile
import app.storyarc.feature.library.isOnDevice
import app.storyarc.feature.library.isShareLocation
import app.storyarc.feature.library.purgeExpiredTombstones
import app.storyarc.feature.library.serverCover
import app.storyarc.navigation.AppSheet
import app.storyarc.navigation.Screen
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * The reading room — the surface the app opens on.
 *
 * The app layer's half of Home: it gathers what the surface is made of and answers the two
 * questions the presentation cannot. Everything it reads is local — the publications the
 * library already holds, the reading positions already on the device, the download library,
 * and the last known state of each source. Nothing here awaits a network call, which is
 * `home-screen`'s central requirement: the surface "renders complete and immediately, with
 * the same shelves in the same order" whether every source is up or every one is down.
 *
 * The assembly itself lives in [HomeShelves], which is pure and asserted on a plain JVM;
 * the drawing lives in [HomeScreen], which is Material's. This is only the wiring between
 * them, and it is deliberately the only part that knows a source exists.
 */
@Composable
internal fun HomeDestination(host: AppHost) {
    val publications by host.library.publications.collectAsStateWithLifecycle()
    val registry by host.library.registry.collectAsStateWithLifecycle()
    val downloads = host.downloads.value

    // Home is the destination the app opens on, so it is the first screen with a reason to
    // ask for the library. Without this the surface was empty until the reader visited the
    // library once and its own effect ran — which reads exactly like the reading history
    // being lost, and is the opposite of `home-screen`'s "renders complete and
    // immediately". Guarded on the library being empty so that coming back to Home does not
    // restart a walk that has already happened.
    LaunchedEffect(Unit) {
        if (host.library.publications.value.isEmpty()) host.library.restoreFolders(host.dependencies.pins)
        // 10.12: the 30-day retention `sources` promises, finally asked about. Once per
        // launch is enough -- nothing expires between here and the next one.
        host.library.purgeExpiredTombstones()
    }

    // Read straight from the local store rather than through the library's own progress map,
    // which is private to it. A second read of a table of at most a few hundred rows, on the
    // device, is cheaper than widening a view model that six other screens share.
    var records by remember { mutableStateOf<List<ReadingProgress>>(emptyList()) }
    // On resume, not on first composition alone: the comic reader is a composable in this
    // activity and the EPUB reader is an activity of its own, so "the reader closed" reaches
    // this screen two different ways and only one of them recomposes it.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumes++ }
    LaunchedEffect(publications, resumes) {
        records = runCatching { host.dependencies.progress.recent(limit = RECORD_LIMIT) }
            .getOrDefault(emptyList())
    }

    // Matched once per reload rather than per lookup. A reading record is found by identity,
    // which matches on whichever component both sides carry -- a walk over the records for
    // every publication is what the library already does, and doing it once here turns
    // every question the assembly asks into a map lookup.
    val progress: Map<String, ReadingProgress> = remember(publications, records) {
        publications
            .mapNotNull { publication ->
                records.firstOrNull { it.identity.matches(publication.identity) }
                    ?.let { publication.id to it }
            }
            .toMap()
    }

    val onDevice = remember(downloads) { downloads.finished.map { it.id }.toSet() }

    /**
     * Whether a publication can be opened at this instant, asked of the library.
     *
     * **This screen used to answer it itself, and got both of the two mistakes the shared
     * rule was written to prevent.** `isReadableNow` in `:feature:library` says in as many
     * words that it deliberately does not use `SourceConnectionState.canFetch` — every
     * network source is probed when the library appears, so treating "still asking" as
     * "cannot be reached" greys the whole shelf on every launch — and deliberately does not
     * consult the format, because dimming a CB7 as well "would conflate 'your network is
     * down' with 'this file is a CB7'". Home's own copy used `canFetch` **and**
     * `publication.isOpenable`.
     *
     * Measured on an emulator rather than reasoned about: with a picked folder answering,
     * Home labelled four part-read publications "Can't be opened right now" and kept doing
     * so for fifty-two seconds, while the library one tap away drew the same publications
     * undimmed and openable. Two screens, one question, two answers.
     *
     * So Home asks the library now. The lambda stays a lambda because `HomeShelves.assemble`
     * takes one, which is what let a second implementation slip in behind it.
     */
    val isReadableNow: (Publication) -> Boolean = { host.library.isReadableNow(it) }

    // `locations` is part of the library's answer and is not a key here, so the surface is
    // keyed on the registry and on the publication list that a scan replaces. A scan that
    // resolves where a publication lives publishes a new list, which is what re-runs this.
    // The reader's own groupings, and which of them they asked to see here. Read from the
    // same store `ShelvesScreen` writes through on every pin, so a pin taken one destination
    // along is on this surface the moment the reader comes back.
    val shelves by host.library.shelves.collectAsStateWithLifecycle()
    val pinned = PinnedShelves.of(host.dependencies.libraryPreferences.pinnedShelves())

    // What each server last said its own shelves were, and what each of its reading lists
    // held when it last answered. Both are read, never asked for: `home-screen` forbids this
    // surface from reaching a source, and `ShelfSync` is what wrote the membership down.
    val remembered = RememberedShelf.of(host.dependencies.libraryPreferences.rememberedShelves())
    val context = LocalContext.current
    val shelfMembers = remember(context) { ShelfEditStore.open(context).queue() }

    val surface: HomeSurface = remember(publications, progress, onDevice, registry, shelves, pinned, remembered) {
        HomeShelves.assemble(
            publications = publications,
            progress = { progress[it.id] },
            isReadableNow = isReadableNow,
            nowEpochMillis = System.currentTimeMillis(),
            shelves = shelves,
            pinned = pinned,
            remembered = remembered,
            members = { shelfMembers.baseline(it) },
        )
    }

    // The reader's shelves, as two shelves of this surface.
    //
    // **Read, never asked for.** `home-screen` forbids this surface from reaching a source, so
    // a server's collection arrives as a `RememberedShelf` -- what that server said the last
    // time `ShelvesScreen` asked it. `openable` is the filter that keeps a card honest: a
    // source that has been removed, or has lost its key, cannot be opened, so its remembered
    // shelves are not named here. Both are the same question, so they are one map.
    val openable: Map<UUID, String> = remember(registry) {
        registry.sources
            .filter { KavitaPage.of(it, host.dependencies.credentials) != null }
            .associate { it.id to it.displayName }
    }
    val finished = remember(progress) {
        progress.filterValues { it.isFinished }.keys
    }

    val listing: HomeShelfListing = remember(shelves, publications, remembered, openable, finished, pinned) {
        HomeShelfIndex.assemble(
            shelves = shelves,
            publications = publications,
            remembered = remembered,
            openableSources = openable,
            finished = finished,
            pinned = pinned,
        )
    }

    // `sources`: the first action opens a comic from the device "with nothing to configure
    // first". Everything, rather than a list of comic types -- a provider resolves `.cbz`
    // through `MimeTypeMap`, which has never heard of it, so a filter naming the comic types
    // would grey out every comic on the device.
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        uri: Uri? -> uri?.let { host.library.importFile(it) }
    }

    // The plain secondary. Android hands a picked folder over as a tree `Uri` and grants
    // access to it only for this process — until the app asks for the grant to be
    // persisted, which can only be done here, with the result in hand. That single call is
    // what makes `local-library`'s "reachable after a device restart" true.
    //
    // It used to be a button reading "Connect a library" that carried the reader to the
    // Library destination, where the empty state named four transports at them. One tap
    // that finishes the job, in the same words iOS uses, replaces it.
    val pickFolder = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { tree: Uri? ->
        if (tree != null) {
            runCatching {
                host.activity.contentResolver.takePersistableUriPermission(
                    tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            host.library.addFolder(tree)
        }
    }

    // The publication a long press's *Add to shelf* row opened the sheet for. `home-screen`
    // forbids [HomeScreen] itself from reaching a source, so the sheet -- which needs the
    // view model -- lives here rather than there, the way [homeShelfArtwork] already does
    // for a question this screen cannot answer on its own.
    var shelving by remember { mutableStateOf<Publication?>(null) }
    var restarting by remember { mutableStateOf<Publication?>(null) }

    // `library-browsing`'s *A publication's actions wherever it is drawn* named the home
    // surface as one of the places a long press offered nothing at all. The menu itself is
    // [HomeScreen]'s own, anchored to the cell it was held on; this is the three facts its
    // gating asks, and the handful of actions only a view model can carry out.
    val publicationFacts: (Publication) -> PublicationActionFacts = { publication ->
        PublicationActionFacts(
            isFinished = publication.id in host.library.finishedPublications(),
            offersRestart = RestartOffer.isOffered(
                publicationCount = 1,
                hasSomethingToClear = publication.id in host.library.finishedPublications() ||
                    host.library.readFraction(publication) != null,
                isWired = true,
            ),
            downloadOffer = DownloadOffer.of(
                publication,
                isKept = host.library.isOnDevice(publication),
                isLocalFile = isOnDevice(host.library.location(publication)),
                isQueueableRemote = PublicationActions.isQueueableRemote(publication),
                isShare = isShareLocation(host.library.location(publication)),
            ),
        )
    }
    val publicationActions = HomePublicationActions(
        onMark = host::mark,
        onRestart = { restarting = it },
        onAddToShelf = { shelving = it },
        onDownload = { publication ->
            host.library.viewModelScope.launch { host.library.keepOffline(setOf(publication.id)) }
        },
        onRemoveDownload = { host.library.forgetKept(setOf(it.id)) },
        onShowDetails = host.openPage,
    )

    HomeScreen(
        surface = surface,
        cover = host.library::cover,
        // A cover leads to the publication's page; Keep reading opens the book. The two
        // are different verbs and `publication-detail` makes the distinction a requirement
        // rather than a habit.
        onOpen = host.openPage,
        onResume = { publication -> resume(host, publication, isReadableNow(publication)) },
        // `home-screen`: finishing from the card "removes it from Keep reading by the same
        // rule that finishing normally does" -- so this is the same call the publication
        // page and the bulk bar make, and the shelf recomputes from the record afterwards.
        // No second rule for leaving that row.
        onFinish = { publication -> host.mark(publication, isRead = true) },
        onShowAll = { section -> showAll(host, section) },
        onOpenFile = { openFile.launch(arrayOf("*/*")) },
        onAddFolder = { pickFolder.launch(null) },
        // The same three the library destination passes. `sources` asks the first-run state
        // to name the four kinds, and home is where a first launch lands, so home offers
        // what the library offers rather than a file and a folder alone.
        onAddCatalogue = { host.sheet(AppSheet.AddOnlineLibrary) },
        onAddKavita = { host.sheet(AppSheet.AddKavita) },
        onAddKomga = { host.sheet(AppSheet.AddKomga) },
        onAddAudiobookshelf = { host.sheet(AppSheet.AddAudiobookshelf) },
        onAddShare = { host.sheet(AppSheet.AddSharedFolder) },
        shelves = listing,
        serverArtwork = { shelf -> homeShelfArtwork(host, shelf) },
        onOpenShelf = { summary -> openShelf(host, summary) },
        // Not a filtered library, unlike every other heading here: the exhaustive list of
        // collections is a screen of its own, and it is the only place a shelf is made,
        // renamed or deleted. `navigation-shell` puts that screen on the Library
        // destination's own stack rather than Home's, so this switches destinations
        // instead of pushing onto whichever one Home already is.
        onShowAllShelves = { kind ->
            host.library.shelvesFocus = kind
            host.navigate { openLibrarySection(Screen.Shelves) }
        },
        actions = publicationActions,
        facts = publicationFacts,
    )

    val shelved = shelving
    if (shelved != null) {
        // `offersDownloadAction = false`: the menu this sheet is reached from already drew
        // Download or Remove download as one of its own rows -- a reader who dismissed one
        // must not meet it again here. The sheet carries no mark or restart row to turn off
        // any more; `PublicationActionMenu` owns those.
        AddToShelfSheet(
            viewModel = host.library,
            publications = listOf(shelved),
            onDismiss = { shelving = null },
            onAddToServerList = { publication, list ->
                host.library.addToServerList(
                    publication,
                    list,
                    host.dependencies.kavitaProgress,
                    host.dependencies.credentials,
                )
            },
            offersDownloadAction = false,
        )
    }

    val restart = restarting
    if (restart != null) {
        RestartConfirmation(
            publication = restart,
            viewModel = host.library,
            onDismiss = { restarting = null },
        )
    }
}

/**
 * A Kavita shelf's own artwork, fetched for the home surface.
 *
 * The owner's field report on v0.1.1: "Kavita collections and reading lists on Home show only
 * a title, no cover." The order is the field report's own decision: the server's own cover,
 * then the first members', then neither. This is the one function on this surface that
 * reaches a source -- `home-screen` forbids [HomeScreen] from doing that itself, which is why
 * the screen takes this as a lambda rather than a view model.
 *
 * Unconditional about the locked-cover request rather than gated on a stored flag: a
 * [RememberedShelf] carries the shelf's name and numbering and nothing about whether its
 * cover is locked, and growing its stored token for one avoided request is a bigger change
 * than trying the route and reading a refusal as "no lock" -- which the cache miss already
 * does for every other request this function makes.
 *
 * Every cover this function decodes goes through [serverCover] rather than a bare
 * `BitmapFactory.decodeByteArray` — the reviewer's own correction on task 22.2: a card that
 * had already asked once, and asks again because it scrolled out of view and back, or because
 * the app relaunched, now reads the answer off disk instead of asking the server for it and
 * decoding it a second time.
 */
private suspend fun homeShelfArtwork(host: AppHost, shelf: RememberedShelf): HomeShelfArtworkOutcome {
    val source = host.library.registry.value.sources.firstOrNull { it.id == shelf.sourceId }
        ?: return HomeShelfArtworkOutcome(HomeShelfCoverPlan.Blank)
    val page = KavitaPage.of(source, host.dependencies.credentials)
        ?: return HomeShelfArtworkOutcome(HomeShelfCoverPlan.Blank)
    val client = KavitaClient(page.address)
    val isList = shelf.kind == RememberedShelfKind.READING_LIST
    val kind = if (isList) "list" else "coll"

    // `collections-and-reading-lists`: the card fetches its own count when it first appears,
    // and caches it in the remembered record. The Home load does not wait for a bulk probe.
    // Null when the server did not answer, so an unreachable server keeps the cached count.
    val members = runCatching {
        if (isList) {
            val items = client.readingListItems(shelf.serverId)
            items.sortedBy { it.order }.take(CompositeCover.TILE_COUNT).map { it.chapterId.toString() } to
                shelf.counted(items)
        } else {
            val series = client.collected(shelf.serverId)
            series.take(CompositeCover.TILE_COUNT).map { it.id.toString() } to shelf.counted(series)
        }
    }.getOrNull()
    val counted = members?.second
    if (counted != null && counted != shelf) {
        val preferences = host.dependencies.libraryPreferences
        preferences.saveRememberedShelves(RememberedShelf.replacing(preferences.rememberedShelves(), counted))
    }

    val locked = host.library.serverCover(
        id = "srv:${source.id}:$kind:${shelf.serverId}",
        maxPixelSize = HOME_SHELF_COVER_PIXELS,
    ) {
        if (isList) client.readingListCover(shelf.serverId) else client.collectionCover(shelf.serverId)
    }
    if (locked != null) {
        return HomeShelfArtworkOutcome(
            plan = HomeShelfCoverPlan.decide(hasLockedCover = true, memberIds = emptyList()),
            covers = mapOf(HOME_SHELF_SOLE_COVER_KEY to locked),
            counted = counted,
        )
    }

    val memberIds = members?.first.orEmpty()

    val memberKind = if (isList) "chapter" else "series"
    val covers = mutableMapOf<String, Bitmap>()
    for (id in memberIds) {
        val numeric = id.toIntOrNull() ?: continue
        val bitmap = host.library.serverCover(
            id = "srv:${source.id}:$memberKind:$numeric",
            maxPixelSize = HOME_SHELF_COVER_PIXELS,
        ) {
            if (isList) client.chapterCover(numeric) else client.seriesCover(numeric)
        } ?: continue
        covers[id] = bitmap
    }

    return HomeShelfArtworkOutcome(
        plan = HomeShelfCoverPlan.decide(hasLockedCover = false, memberIds = memberIds),
        covers = covers,
        counted = counted,
    )
}

/**
 * The pixel size a server shelf's card is cached at.
 *
 * [ShelfCover]'s own default is 180.dp; this is device-independent because [homeShelfArtwork]
 * has no [androidx.compose.ui.unit.Dp] to read one from -- it runs from `LaunchedEffect`,
 * off the composition that would give it a density. A cache key one card's own width off from
 * the pixels it draws costs a re-fetch the first time a density disagrees, not a wrong image.
 */
private const val HOME_SHELF_COVER_PIXELS = 360

/**
 * What taking a shelf's card does.
 *
 * A shelf the reader made opens its own detail screen, as it does from the shelves screen. A
 * shelf a server defined opens that server's page for it, which is where an unreachable server
 * is reported -- and reporting it there is what keeps this surface silent about the network.
 *
 * A remembered shelf whose source has lost its key is not on this surface at all, so the
 * fallback is unreachable rather than a silent nothing; it is still written, because a lambda
 * that cannot fail quietly is worth a line.
 */
private fun openShelf(host: AppHost, summary: HomeShelfSummary) {
    when (val where = summary.destination) {
        is HomeShelfDestination.OnDevice -> host.navigate {
            push(
                if (summary.kind == RememberedShelfKind.READING_LIST) {
                    Screen.ReadingList(where.id)
                } else {
                    Screen.Collection(where.id)
                },
            )
        }

        is HomeShelfDestination.OnServer -> {
            val source = host.library.registry.value.sources
                .firstOrNull { it.id == where.shelf.sourceId }
                ?: return
            val page = KavitaPage.of(source, host.dependencies.credentials) ?: return
            host.navigate {
                push(
                    Screen.ServerShelfPage(
                        ServerShelf(
                            server = page,
                            id = where.shelf.serverId,
                            title = where.shelf.title,
                            isList = where.shelf.kind == RememberedShelfKind.READING_LIST,
                        ),
                    ),
                )
            }
        }
    }
}

/**
 * What taking the Keep reading card does.
 *
 * Readable now: straight into the reader at the recorded position, with no intermediate
 * screen, which `home-screen` asks for by name and `publication-detail` repeats from the
 * other side — resuming happens "without this page in between".
 *
 * Not readable now: through [AppHost.browse], the one rule that already decides what an
 * unreachable or refused source leads to. `home-screen` requires the entry to still be
 * offered "with what it needs stated plainly" — and the screen that names the source and
 * offers to try again is exactly that, rather than a tap that does nothing.
 *
 * Every other shelf on this surface is covers, and a cover goes to [AppHost.openPage].
 */
private fun resume(host: AppHost, publication: Publication, isReadableNow: Boolean) {
    if (isReadableNow) {
        host.library.location(publication)?.let { host.open(publication, it) }
        return
    }
    val source = host.library.registry.value.sources.firstOrNull { it.id == publication.sourceId }
    if (source != null) host.browse(source, "")
}

/**
 * Where a shelf's heading leads.
 *
 * `home-screen`: "no shelf silently truncates without offering the rest" — the heading
 * leads to the library "filtered to match the shelf". The filter is set on the library's
 * own query, which is the thing that already persists, so a reader who arrives this way and
 * then narrows further is working on one view rather than on a copy of one.
 *
 * The search term is cleared and everything else the reader set is kept: they chose those
 * filters, and a heading is not a reason to undo them.
 */
private fun showAll(host: AppHost, section: HomeSection) {
    val current = host.library.query.value
    val filtered: LibraryQuery = when (section) {
        HomeSection.KEEP_READING -> current.copy(
            search = "",
            readStates = setOf(ReadState.IN_PROGRESS),
            sort = LibrarySort.LAST_READ,
        )

        // The successors are unread by definition, and a series reads in order, so the
        // library shows them the way a shelf of a series is shelved.
        HomeSection.UP_NEXT -> current.copy(
            search = "",
            readStates = setOf(ReadState.UNREAD),
            sort = LibrarySort.SERIES,
        )

        // No read state: what arrived recently is interesting whether or not it has been
        // opened, and narrowing it to unread would hide the volume the reader added and
        // started the same evening.
        HomeSection.RECENTLY_ADDED -> current.copy(
            search = "",
            readStates = emptySet(),
            sort = LibrarySort.DATE_ADDED,
        )

        HomeSection.FINISHED -> current.copy(
            search = "",
            readStates = setOf(ReadState.FINISHED),
            sort = LibrarySort.LAST_READ,
        )
    }
    host.library.setQuery(filtered)
    host.goToLibrary()
}

/**
 * How many reading records the surface is built from.
 *
 * The same number the library reads, and for the same reason: Keep reading holds twelve and
 * the finished shelf a few more, so a few hundred of the most recent records is far more
 * than any shelf can show and far less than a library's whole history.
 */
private const val RECORD_LIMIT = 500
