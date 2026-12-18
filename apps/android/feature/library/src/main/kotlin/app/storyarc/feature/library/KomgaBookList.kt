package app.storyarc.feature.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.storyarc.core.designsystem.control.MIN_TOUCH_TARGET
import app.storyarc.core.designsystem.navigation.StoryArcLoadingIndicator
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.komga.KomgaBook
import app.storyarc.core.komga.KomgaClient
import app.storyarc.core.komga.KomgaSync
import app.storyarc.core.model.Publication
import app.storyarc.core.persistence.DownloadStore
import app.storyarc.core.persistence.KomgaOrigin
import app.storyarc.core.persistence.KomgaProgressStore
import app.storyarc.core.persistence.KomgaUnsent
import app.storyarc.core.persistence.ProgressStore
import kotlinx.coroutines.launch

/** What a book list needs from the screen around it. */
internal class KomgaBookContext(
    val page: KomgaSourcePage,
    val client: KomgaClient,
    val store: KomgaProgressStore,
    val progress: ProgressStore?,
    val queue: DownloadQueue?,
    val onOpen: (Publication, String) -> Unit,
)

/**
 * A paged list of books. A series' list leads with Continue; a read list's does not, because
 * its order is the list's own. Open and Keep both go through the download queue.
 * iOS's `KomgaBookList` is the twin.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun KomgaBookList(
    pager: KomgaPager<KomgaBook>,
    context: KomgaBookContext,
    seriesName: String?,
    summary: String,
    modifier: Modifier,
    contentPadding: PaddingValues,
    lists: Boolean = false,
) {
    val palette = LocalStoryArcPalette.current
    val android = LocalContext.current
    val scope = rememberCoroutineScope()
    var fetching by remember(pager) { mutableStateOf<String?>(null) }
    var notice by remember(pager) { mutableStateOf<String?>(null) }
    val marked = remember(pager) { mutableStateMapOf<String, KomgaBooks.ReadState>() }
    var kept by remember(pager) { mutableStateOf<Set<String>>(emptySet()) }
    val sourceId = komgaSourceId(context.page)
    val notSent = stringResource(R.string.kavita_open_not_sent, context.page.title)
    val unreadable = stringResource(R.string.kavita_open_unreadable, context.page.title)

    fun stateOf(book: KomgaBook) = marked[book.id] ?: KomgaBooks.state(book)

    LaunchedEffect(pager) {
        if (!pager.hasLoaded) pager.loadNext()
    }
    LaunchedEffect(pager.items) {
        val progress = context.progress ?: return@LaunchedEffect
        if (pager.items.isEmpty()) return@LaunchedEffect
        KomgaSync.pull(pager.items, context.page.id, context.page.address, context.store, progress)
    }
    LaunchedEffect(sourceId, pager.items.size) {
        val downloads = DownloadStore.open(android).library()
        kept = pager.items.map { it.id }
            .filter { sourceId != null && downloads[KomgaOpening.downloadId(it, sourceId)] != null }
            .toSet()
    }

    // Keeping is fetching without opening: the file lands as a download either way.
    fun bring(book: KomgaBook, thenOpen: Boolean) {
        val queue = context.queue ?: return
        val id = sourceId ?: return
        scope.launch {
            fetching = book.id
            notice = null
            val opening = KomgaOpening(android, context.page.address, id, context.store, context.progress, queue)
            when (val result = opening.fetch(book, seriesName ?: book.seriesTitle)) {
                is KomgaOpening.Result.Opened -> {
                    kept = kept + book.id
                    if (thenOpen) context.onOpen(result.publication, result.path)
                }
                KomgaOpening.Result.NotSent ->
                    notice = notSent
                KomgaOpening.Result.Unreadable ->
                    notice = unreadable
            }
            fetching = null
        }
    }

    fun mark(book: KomgaBook, read: Boolean) {
        val origin = KomgaOrigin(context.page.id, book.id, book.media.pagesCount)
        scope.launch {
            KomgaSync.report(
                if (read) KomgaUnsent(origin, completed = true) else KomgaUnsent(origin, unread = true),
                context.page.address, context.store,
            )
            marked[book.id] = if (read) KomgaBooks.ReadState.READ else KomgaBooks.ReadState.UNREAD
        }
    }

    val target = if (seriesName != null) {
        KomgaBooks.continueTarget(pager.items.filter { stateOf(it) != KomgaBooks.ReadState.READ })
    } else {
        null
    }

    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        if (summary.isNotBlank()) {
            item(key = "summary") {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(bottom = StoryArcSpace.md),
                )
            }
        }
        target?.let { next ->
            item(key = "continue") {
                Button(
                    onClick = { bring(next, thenOpen = true) },
                    enabled = fetching == null,
                    modifier = Modifier.fillMaxWidth().padding(bottom = StoryArcSpace.md),
                ) {
                    Text(stringResource(R.string.kavita_continue, next.title))
                }
            }
        }
        pager.failure?.let { error ->
            item(key = "failure") {
                Text(
                    text = if (lists) KomgaMessage.ofLists(android, error, context.page.title)
                    else KomgaMessage.of(android, error, context.page.title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary,
                )
            }
        }
        notice?.let { message ->
            item(key = "notice") { Text(message, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary) }
        }
        if (pager.hasLoaded && pager.items.isEmpty() && pager.failure == null) {
            item(key = "empty") { Text(stringResource(R.string.kavita_empty), color = palette.textSecondary) }
        }
        items(pager.items, key = { it.id }) { book ->
            KomgaBookRow(
                book = book,
                state = stateOf(book),
                isFetching = fetching == book.id,
                isKept = book.id in kept,
                onOpen = { bring(book, thenOpen = true) },
                onKeep = { bring(book, thenOpen = false) },
                onMark = { mark(book, stateOf(book) != KomgaBooks.ReadState.READ) },
            )
        }
        if (pager.hasMore && pager.failure == null) {
            item(key = "more") { LaunchedEffect(pager.items.size) { pager.loadNext() } }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KomgaBookRow(
    book: KomgaBook,
    state: KomgaBooks.ReadState,
    isFetching: Boolean,
    isKept: Boolean,
    onOpen: () -> Unit,
    onKeep: () -> Unit,
    onMark: () -> Unit,
) {
    val palette = LocalStoryArcPalette.current
    var menuOpen by remember { mutableStateOf(false) }
    val detail = if (!book.isServable) {
        stringResource(R.string.komga_book_unservable)
    } else {
        stringResource(R.string.komga_book_pages, book.media.pagesCount)
    }
    val stated = when {
        isFetching -> stringResource(R.string.kavita_fetching)
        state == KomgaBooks.ReadState.READ -> stringResource(R.string.library_read_state_finished)
        isKept -> stringResource(R.string.kavita_kept)
        else -> null
    }
    val spoken = listOfNotNull(book.title, detail, stated).joinToString(", ")
    androidx.compose.foundation.layout.Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.sm),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                enabled = !isFetching && book.isServable,
                onClick = onOpen,
                onLongClick = { menuOpen = true },
                onLongClickLabel = stringResource(R.string.kavita_chapter_actions),
            )
            .defaultMinSize(minHeight = MIN_TOUCH_TARGET)
            .padding(vertical = StoryArcSpace.xs)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (book.isServable) palette.textPrimary else palette.textSecondary,
            )
            Text(detail, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        }
        when {
            isFetching -> StoryArcLoadingIndicator(modifier = Modifier.padding(2.dp))
            state == KomgaBooks.ReadState.READ -> Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = palette.accent)
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.library_action_open)) },
                enabled = !isFetching && book.isServable,
                onClick = { menuOpen = false; onOpen() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.kavita_keep)) },
                enabled = !isKept && book.isServable,
                onClick = { menuOpen = false; onKeep() },
            )
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (state == KomgaBooks.ReadState.READ) R.string.komga_mark_unread else R.string.komga_mark_read,
                        ),
                    )
                },
                onClick = { menuOpen = false; onMark() },
            )
        }
    }
}
