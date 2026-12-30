package app.storyarc.feature.library

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.storyarc.core.designsystem.navigation.StoryArcLoadingIndicator
import app.storyarc.core.designsystem.control.MIN_TOUCH_TARGET
import app.storyarc.core.designsystem.cover.rememberRemoteCover
import app.storyarc.core.designsystem.grid.coverMaximumWidth
import app.storyarc.core.designsystem.grid.rememberCoverColumns
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcColor
import app.storyarc.core.designsystem.tokens.StoryArcRadius
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.format.CoverOverrideStore
import app.storyarc.core.format.PublicationIndexer
import app.storyarc.core.kavita.KavitaClient
import app.storyarc.core.kavita.KavitaReadingListItem
import app.storyarc.core.kavita.KavitaSeries
import app.storyarc.core.model.MetadataOrigin
import app.storyarc.core.model.Publication
import app.storyarc.core.model.PublicationFormat
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ShelfConflictNotice
import app.storyarc.core.model.ShelfEntry
import app.storyarc.core.model.ShelfKey
import app.storyarc.core.model.ShelfMerge
import app.storyarc.core.persistence.KavitaOrigin
import app.storyarc.core.persistence.KavitaProgressStore
import app.storyarc.core.persistence.ProgressStore
import app.storyarc.core.persistence.ShelfEditStore
import app.storyarc.core.persistence.serverIdentifier
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The series in one of a server's collections.
 *
 * A collection groups series and has no order, so this is the same grid of covers a library
 * uses rather than the numbered run a reading list needs.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun KavitaCollectionScreen(
    server: KavitaPage,
    collectionId: Int,
    title: String,
    onOpenSeries: (KavitaSeries) -> Unit,
    onBack: () -> Unit,
    /** The app-level queue a whole-collection download goes through. Null draws no download. */
    queue: DownloadQueue? = null,
) {
    val palette = LocalStoryArcPalette.current
    val client = remember(server.address) { KavitaClient(server.address) }
    var series by remember(collectionId) { mutableStateOf<List<KavitaSeries>>(emptyList()) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(collectionId) {
        series = runCatching { client.collected(collectionId) }.getOrDefault(emptyList())
    }

    Scaffold(
        containerColor = palette.surfaceCanvas,
        topBar = {
            ShelfBar(title, onBack) {
                // Task 7.8: a collection holds series, so the chapters are the series' own.
                KavitaShelfBulkMenu(
                    server = server,
                    client = client,
                    queue = queue,
                    snackbars = snackbar,
                    load = {
                        KavitaShelfBulk.held(series) { client.collected(collectionId) }
                            ?.let { held -> KavitaShelfBulk.chaptersOf(held) { client.volumes(it) } }
                    },
                    onMarked = {},
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { insets ->
        LazyVerticalGrid(
            columns = rememberCoverColumns(),
            contentPadding = PaddingValues(StoryArcSpace.gutter),
            horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.md),
            verticalArrangement = Arrangement.spacedBy(StoryArcSpace.md),
            modifier = Modifier.fillMaxSize().padding(insets),
        ) {
            items(series, key = { it.id }) { each ->
                KavitaSeriesCell(each, client) { onOpenSeries(each) }
            }
        }
    }
}

/**
 * The entries in one of a server's reading lists, in the server's order.
 *
 * Numbered, because the order is the point. A collection has none and this does.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun KavitaListScreen(
    server: KavitaPage,
    listId: Int,
    title: String,
    onOpen: (Publication, String) -> Unit,
    onBack: () -> Unit,
    /** Where an opened entry's first position is written. See [seedKavitaOpen]. */
    progress: ProgressStore? = null,
    /** The app-level queue a whole-list download goes through. Null draws no download. */
    queue: DownloadQueue? = null,
) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current
    val retryLabel = stringResource(R.string.catalogue_retry)
    val ledger = LocalActivity.current?.ledger
    val scope = rememberCoroutineScope()
    val client = remember(server.address) { KavitaClient(server.address) }
    val overrides = remember(context) {
        CoverOverrideStore(CoverOverrideStore.directoryIn(context.filesDir))
    }
    var items by remember(listId) { mutableStateOf<List<KavitaReadingListItem>>(emptyList()) }
    var fetching by remember(listId) { mutableStateOf<Int?>(null) }
    // Where a failed open is said. A snackbar rather than a line in the list: the reader who
    // tapped entry forty is looking at entry forty, not at the top of the list.
    val snackbar = remember { SnackbarHostState() }

    // The order this device has given the list and the server has not taken yet. Read from
    // the same queue a failed position waits in. Empty means the server holds the reader's
    // order already, which is the ordinary case.
    var wanted by remember(listId) { mutableStateOf<List<Int>>(emptyList()) }

    // The push this screen started last, so the next one waits for it. Kavita moves an entry
    // by position, and a position only means anything against the order the server is in. Two
    // moves a second apart would otherwise plan against the same read and land interleaved,
    // leaving the list in an order nobody asked for.
    var pushing by remember(listId) { mutableStateOf<Job?>(null) }

    LaunchedEffect(listId) {
        wanted = KavitaSync.wantedOrder(KavitaProgressStore.open(context), server.id, listId)
        items = runCatching { client.readingListItems(listId) }
            .onFailure { why ->
                if (why is kotlin.coroutines.cancellation.CancellationException) throw why
                // An empty list with no sentence reads as "this list has nothing in it".
                scope.launch { snackbar.showSnackbar(listFailure(context, title, server.title, why)) }
            }
            .getOrDefault(emptyList())
            .sortedBy { it.order }
    }

    // Edits this device has made that the server has not taken yet.
    //
    // `collections-and-reading-lists` requires an edit made while the server was unreachable
    // to be "applied locally" and its pending state to be "visible on the list".
    val pending = remember(listId, items) {
        ShelfEditStore.open(context).queue().pending(ShelfKey(server.id, listId))
    }
    // The server's entries in the reader's order, with the outstanding ones after them.
    // ShelfSync and ShelfMerge decide both orders, so a test can assert them without a server.
    val rows = ShelfMerge.projecting(
        remote = ShelfSync.arranged(
            items.map { ShelfEntry(it.chapterId.toString(), it.displayName, false) },
            wanted.map { it.toString() },
        ),
        pending = pending,
    )

    // Applies a move, and owes the server the order it produced. The rows move first and the
    // send is attempted after, which is the order `collections-and-reading-lists` asks for --
    // the edit is "applied locally, marked pending, and pushed on reconnection".
    // KavitaSync.reorder writes it down before it tries, so a refused send is a queue entry
    // rather than a lost order.
    fun move(from: Int, to: Int) {
        val held = rows.filterNot { it.isPending }.map { it.id }
        val (order, baseline) = ShelfSync.dragged(held, from, to) ?: return
        items = order.mapNotNull { id -> items.firstOrNull { it.chapterId == id } } +
            items.filterNot { it.chapterId in order }
        val previous = pushing
        pushing = scope.launch {
            previous?.join()
            val store = KavitaProgressStore.open(context)
            KavitaSync.reorder(
                store,
                server.address,
                server.id,
                listId,
                order,
                baseline = baseline,
                onOrderConflict = {
                    // Task 7.4: the server moved since `baseline`, so the drag was dropped
                    // rather than sent over whatever changed it there. The server's order
                    // wins, so the rows show it again.
                    runCatching { client.readingListItems(listId) }
                        .onSuccess { fetched -> items = fetched.sortedBy { it.order } }
                    ShelfEditStore.open(context).update {
                        it.noting(
                            ShelfConflictNotice(
                                shelf = ShelfKey(server.id, listId),
                                shelfName = title,
                                at = System.currentTimeMillis(),
                                isOrder = true,
                            ),
                        )
                    }
                },
            )
            wanted = KavitaSync.wantedOrder(store, server.id, listId)
        }
    }

    // Task 12.6: takes an entry out of the list here first, then owes the server its removal,
    // after the push before it for the reason `pushing` gives. KavitaSync holds a removal the
    // server does not take, as it holds a move.
    fun remove(entry: KavitaReadingListItem) {
        items = items - entry
        val previous = pushing
        pushing = scope.launch {
            previous?.join()
            KavitaSync.removeEntry(
                KavitaProgressStore.open(context),
                server.address,
                server.id,
                listId,
                entry.id,
                entry.order,
            )
        }
    }

    Scaffold(
        containerColor = palette.surfaceCanvas,
        topBar = {
            ShelfBar(title, onBack) {
                // Task 7.8: the list's own entries are the chapters, and a mark is read back
                // from the server so the rows show the state it now holds.
                KavitaShelfBulkMenu(
                    server = server,
                    client = client,
                    queue = queue,
                    snackbars = snackbar,
                    load = {
                        KavitaShelfBulk.held(items) { client.readingListItems(listId) }
                            ?.let { held -> KavitaShelfBulk.chaptersOf(held) }
                    },
                    onMarked = {
                        scope.launch {
                            runCatching { client.readingListItems(listId) }
                                .onSuccess { fetched -> items = fetched.sortedBy { it.order } }
                        }
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(insets),
            contentPadding = PaddingValues(StoryArcSpace.gutter),
        ) {
            // Tasks 6.4 and 5.1 of `cover-for-every-publication`: the list's own cover, and
            // the write-back button once the reader has chosen one.
            item(key = "cover") { KavitaListCoverControls(server.id, listId, client, overrides) }
            // `collections-and-reading-lists`: a list "shows how many entries are finished
            // and where the user's position is". One sentence above the rows, as the local
            // list's own screen already draws it, and absent when the server said nothing
            // about any entry rather than claiming none are finished.
            ServerListProgress.summary(items.map { it.pagesRead to it.pagesTotal })?.let {
                item(key = "progress") { ServerListSummary(it) }
            }
            if (wanted.isNotEmpty()) {
                // `collections-and-reading-lists` wants a pending edit "visible on the list".
                // An order is one edit about every row, so it is said once, above them.
                item {
                    Text(
                        text = stringResource(R.string.shelves_pending_order),
                        style = MaterialTheme.typography.bodySmall,
                        color = StoryArcColor.Status.offline,
                    )
                }
            }
            itemsIndexed(rows, key = { _, row -> row.id }) { index, row ->
                val entry = items.firstOrNull { it.chapterId.toString() == row.id }
                val held = rows.count { !it.isPending }
                EntryRow(
                    row = row,
                    number = index + 1,
                    series = entry?.seriesName?.takeIf { it != row.title },
                    // A pending entry is not on the server yet, so the server has no read
                    // state for it and none is claimed.
                    progress = entry
                        ?.let { ServerListProgress.of(it.pagesRead, it.pagesTotal) }
                        ?: ServerListProgress.State.Unknown,
                    // Fetched inside the row, so a list of seventy-seven asks the server
                    // only for the rows a reader has actually scrolled to.
                    // The reader's own picture first, as the publication page draws it: a
                    // chosen cover is the ladder's top rung, and the only one a server row
                    // can reach. The server's own cover only where the reader chose none.
                    cover = rememberChapterCover(entry?.chapterId) { id ->
                        chapterCover(overrides, server.id, id, client::chapterCover)
                    },
                    isFetching = fetching?.toString() == row.id,
                    // An entry the server has not heard of has no place in the server's own
                    // order, so it cannot be moved into one.
                    canMoveUp = !row.isPending && index > 0,
                    canMoveDown = !row.isPending && index + 1 < held,
                    onUp = { move(index, index - 1) },
                    onDown = { move(index, index + 1) },
                    // A pending entry is not on the server yet, so there is nothing to remove.
                    onRemove = entry?.takeUnless { row.isPending }?.let { leaving -> { remove(leaving) } },
                ) {
                    if (entry == null) return@EntryRow
                    scope.launch {
                        // Asking again from the failure sentence runs the same open once more.
                        var again = true
                        while (again) {
                            again = false
                            fetching = entry.chapterId
                            val opening = fetchEntry(
                                context,
                                client,
                                entry,
                                server.id,
                                KavitaProgressStore.open(context),
                                ledger,
                            )
                            fetching = null
                            if (opening is EntryOpening.Opened) {
                                seedKavitaOpen(opening.publication, entry.pagesRead, entry.pagesTotal, progress)
                                // Task 7.3: remembered before the reader opens, so its own
                                // next-entry offer can ask this list rather than the local one.
                                ServerListContext.opened(
                                    ServerListContext.Place(
                                        serverId = server.id,
                                        serverAddress = server.address,
                                        listId = listId,
                                        entries = items,
                                        position = items.indexOf(entry),
                                    ),
                                )
                                onOpen(opening.publication, opening.path)
                            }
                            opening.failure(context, entry.displayName, server.title)?.let {
                                val answer = snackbar.showSnackbar(
                                    it,
                                    actionLabel = retryLabel,
                                    withDismissAction = true,
                                    duration = SnackbarDuration.Long,
                                )
                                again = answer == SnackbarResult.ActionPerformed
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ShelfBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        actions = actions,
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.catalogue_back),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        },
    )
}

@Composable
internal fun EntryRow(
    row: ShelfEntry,
    number: Int,
    series: String?,
    progress: ServerListProgress.State,
    /** The chapter's own artwork, or null while it is being fetched or if it never arrives. */
    cover: Bitmap?,
    isFetching: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    /** Task 12.6: removes the entry from the server list. Null draws no control. */
    onRemove: (() -> Unit)? = null,
    onOpen: () -> Unit,
) {
    val palette = LocalStoryArcPalette.current

    // Drawn only where there is something to draw. An unread entry carries no badge, as an
    // unread publication carries none in the library, and says so to a screen reader below.
    val drawn = when (progress) {
        is ServerListProgress.State.Finished ->
            stringResource(R.string.library_read_state_finished)
        is ServerListProgress.State.Part ->
            stringResource(R.string.library_cell_progress, progress.percent)
        else -> null
    }
    // What the row is to a reader who cannot see it: its place in the order, what it is, and
    // its read state in the library's own words -- including "Unread", which is the one
    // state with nothing to look at.
    val said = when (progress) {
        is ServerListProgress.State.Unread ->
            stringResource(R.string.library_read_state_unread)
        else -> drawn
    }
    val spoken = listOfNotNull("$number.", row.title, series, said).joinToString(" ")

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.sm),
        modifier = Modifier
            .fillMaxWidth()
            // A pending entry cannot be opened from here: the server is what would hand the
            // file over, and it has not heard of this entry yet.
            .clickable(enabled = !isFetching && !row.isPending, onClick = onOpen)
            .defaultMinSize(minHeight = MIN_TOUCH_TARGET)
            .padding(vertical = StoryArcSpace.xs)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
    ) {
        Text(
            text = "$number",
            style = MaterialTheme.typography.labelLarge,
            color = palette.textTertiary,
        )
        // The library's own cover shape, at a row's height. Decorative: the row says what it
        // is in one merged label above, so a second description here would read it twice.
        Surface(
            color = palette.surfaceRaised,
            shape = RoundedCornerShape(StoryArcRadius.sm),
            modifier = Modifier.height(POSTER_HEIGHT).aspectRatio(2f / 3f),
        ) {
            cover?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.bodyLarge,
                color = palette.textPrimary,
            )
            if (row.isPending) {
                // Grey rather than red: an unsent edit is offline, and `sources` makes
                // offline a normal state.
                Text(
                    text = stringResource(R.string.shelves_pending_entry),
                    style = MaterialTheme.typography.bodySmall,
                    color = StoryArcColor.Status.offline,
                )
            } else {
                val beneath = listOfNotNull(series, drawn)
                if (beneath.isNotEmpty()) {
                    Text(
                        // One line rather than two: the row is a list entry, and a second
                        // stacked line under every title turns the order into a wall.
                        text = beneath.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                    )
                }
            }
        }
        if (isFetching) {
            StoryArcLoadingIndicator(modifier = Modifier.padding(2.dp))
        }
        // Two buttons rather than a drag, which is what a local reading list already offers
        // here: the same control on both of this platform's reading lists beats matching the
        // other platform on one of them.
        IconButton(onClick = onUp, enabled = canMoveUp) {
            Icon(
                Icons.Filled.ArrowUpward,
                contentDescription = stringResource(R.string.shelves_move_up, row.title),
                tint = palette.textSecondary,
            )
        }
        IconButton(onClick = onDown, enabled = canMoveDown) {
            Icon(
                Icons.Filled.ArrowDownward,
                contentDescription = stringResource(R.string.shelves_move_down, row.title),
                tint = palette.textSecondary,
            )
        }
        // The same control, icon and words a local reading list's row already draws.
        if (onRemove != null) {
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.shelves_remove_entry, row.title),
                    tint = palette.textSecondary,
                )
            }
        }
    }
}

/**
 * How one try to open a reading-list entry ended.
 *
 * A failed open used to clear the row's spinner and say nothing, so the reader could not tell
 * a refusal from a wait. `kavita-server` asks that a failure state its reason instead.
 */
internal sealed interface EntryOpening {
    data class Opened(val publication: Publication, val path: String) : EntryOpening

    /** The chapter did not open, and [reason] says why. */
    data class Failed(val reason: EntryFailure) : EntryOpening
}

/**
 * Fetches one entry's chapter and indexes it, the way the chapter list does.
 *
 * A reading-list entry used to open with neither an origin nor a recorded server identity:
 * the reader could read here and the position never left the device, because nothing named
 * which server or which chapter it belonged to.
 *
 * Internal rather than private: `collections-and-reading-lists` task 7.3 asks the reader's
 * own next-entry offer to fetch a server list's next chapter "the way the list screen does",
 * and `ServerListContext` is the other caller.
 */
internal suspend fun fetchEntry(
    context: Context,
    client: KavitaClient,
    entry: KavitaReadingListItem,
    sourceId: String,
    store: KavitaProgressStore,
    activity: ActivityJobs? = null,
): EntryOpening {
    // A chapter kept offline opens from where the queue put it, and is never deleted here.
    val kept = keptChapterFile(context, store, entry.chapterId)
    // The row leaves when the reader opens the chapter or the fetch fails, so it ends on every path.
    val file = kept ?: try {
        OpenFetchJob.start(activity, entry.chapterId, entry.displayName, context.getString(R.string.activity_opening))
        failing {
            streamChapter(context, client, entry.chapterId) { received, total ->
                OpenFetchJob.progress(activity, entry.chapterId, received, total)
            }
        }.getOrElse { return EntryOpening.Failed(EntryFailure.of(it)) }
    } finally {
        OpenFetchJob.end(activity, entry.chapterId)
    }
    // A list item can answer 0 for its library or volume, and a progress report names both.
    val place = EntryPlace.resolve(
        libraryId = entry.libraryId,
        volumeId = entry.volumeId,
        chapterId = entry.chapterId,
        seriesId = entry.seriesId,
        volumes = { client.volumes(it) },
        libraryOf = { client.seriesDetail(it).libraryId },
    )
    return runCatching {
        val indexed = PublicationIndexer.index(file, catalogueSeries = entry.seriesName)
        val origin = KavitaOrigin(
            sourceId = sourceId,
            libraryId = place.libraryId,
            seriesId = entry.seriesId,
            volumeId = place.volumeId,
            chapterId = entry.chapterId,
            pages = entry.pagesTotal,
        )
        val publication = indexed.copy(
            identity = indexed.identity.recordingServer(origin.serverIdentifier),
        )
        store.remember(publication.id, origin)
        EntryOpening.Opened(publication, file.absolutePath)
    }.getOrElse {
        // Dropped, so the next try fetches again: a cached file is reused as it is, and a body
        // that was not a comic must not become the chapter for ever.
        if (kept == null) file.delete()
        EntryOpening.Failed(EntryFailure.Unreadable)
    }
}

/** The sentence a failed open owes the reader, which entry and why, or null when it opened. */
internal fun EntryOpening.failure(context: Context, title: String, server: String): String? {
    val reason = when (this) {
        is EntryOpening.Opened -> return null
        is EntryOpening.Failed -> reason
    }
    return context.getString(R.string.kavita_open_failed, title) + " " + context.getString(reason.message, server)
}

/** The sentence a list that did not load owes the reader: which list, and why. */
internal fun listFailure(context: Context, title: String, server: String, error: Throwable): String =
    context.getString(R.string.kavita_list_failed, title) + " " +
        context.getString(EntryFailure.of(error).message, server)

/** How tall an entry's poster is. A row, not a cell: the list is a run of titles. */
private val POSTER_HEIGHT = 56.dp

/**
 * One chapter's artwork, fetched once per chapter and kept for as long as the row is composed.
 *
 * Through the client rather than an image loader, for the reason `KavitaSeriesCell` gives:
 * Kavita's image routes want the reader's key and a loader has nowhere to put one. [load] is
 * a parameter rather than the client itself so a test can count what a screen asked for.
 *
 * A chapter with no artwork, or a fetch that fails, leaves null — the row keeps its number,
 * its title and its place, which is what `collections-and-reading-lists` asks for.
 */
/**
 * A reading-list entry's cover: the reader's own picture where they chose one, and the
 * server's cover only where they did not.
 */
internal suspend fun chapterCover(
    overrides: CoverOverrideStore,
    serverId: String,
    chapterId: Int,
    server: suspend (Int) -> ByteArray,
): ByteArray =
    withContext(Dispatchers.IO) { overrides.bytes(chapterPublication(serverId, chapterId)) }
        ?: server(chapterId)

/**
 * A Kavita chapter as the library names it, for the one question a list entry asks of the
 * cover-override store. The identity is the one `KavitaContributor.publication` gives the same
 * chapter, so the store files both under one key.
 */
private fun chapterPublication(serverId: String, chapterId: Int) = Publication(
    identity = PublicationIdentity(
        serverIdentifier = PublicationIdentity.ServerIdentifier(
            UUID.fromString(serverId),
            "chapter:$chapterId",
        ),
    ),
    format = PublicationFormat.CBZ,
    displayTitle = "",
    origin = MetadataOrigin.AUTHORITATIVE,
)

@Composable
internal fun rememberChapterCover(chapterId: Int?, load: suspend (Int) -> ByteArray): Bitmap? {
    val posterPixels = with(LocalDensity.current) { POSTER_HEIGHT.roundToPx() }
    return rememberRemoteCover(chapterId, posterPixels) { chapterId?.let { load(it) } }
}

/**
 * The longer side of the widest cover cell, in pixels: what a server cover is decoded to.
 *
 * The grids draw a 2:3 cover across a column no wider than [coverMaximumWidth], so this
 * is that width and a half, at this window's density and text size.
 */
@Composable
internal fun rememberCoverPixels(): Int {
    val density = LocalDensity.current
    return with(density) { (coverMaximumWidth(density.fontScale) * 1.5f).roundToPx() }
}

/**
 * How much of a server's reading list is behind the reader.
 *
 * `collections-and-reading-lists`: a list "shows how many entries are finished and where the
 * user's position is". Drawn only when the server said something about at least one entry —
 * [ServerListProgress.summary] answers null otherwise, and a list of unknowns says nothing
 * rather than claiming none are finished.
 */
@Composable
internal fun ServerListSummary(counted: ServerListProgress.Counted) {
    Text(
        text = stringResource(R.string.shelves_list_progress, counted.finished, counted.of),
        style = MaterialTheme.typography.labelLarge,
        color = LocalStoryArcPalette.current.textSecondary,
        modifier = Modifier.padding(bottom = StoryArcSpace.xs),
    )
}
