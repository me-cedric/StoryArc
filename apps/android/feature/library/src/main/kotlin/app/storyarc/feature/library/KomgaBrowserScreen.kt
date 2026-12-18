package app.storyarc.feature.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.storyarc.core.designsystem.control.MIN_TOUCH_TARGET
import app.storyarc.core.designsystem.cover.rememberRemoteCover
import app.storyarc.core.designsystem.grid.rememberCoverColumns
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcRadius
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.komga.KomgaClient
import app.storyarc.core.komga.KomgaCollection
import app.storyarc.core.komga.KomgaLibrary
import app.storyarc.core.komga.KomgaReadList
import app.storyarc.core.komga.KomgaSeries
import app.storyarc.core.komga.KomgaSync
import app.storyarc.core.model.Publication
import app.storyarc.core.persistence.KomgaProgressStore
import app.storyarc.core.persistence.ProgressStore
import java.util.UUID

/**
 * Where in a Komga server the reader is. The server's own structure, not a flattened one: each
 * level is a screen on the stack, so back walks out one level at a time.
 */
sealed interface KomgaLevel {
    data object Libraries : KomgaLevel
    data class Library(val library: KomgaLibrary) : KomgaLevel
    data class Detail(val series: KomgaSeries) : KomgaLevel
    data object ReadLists : KomgaLevel
    data object Collections : KomgaLevel
    data class ReadList(val list: KomgaReadList) : KomgaLevel
    data class Collection(val collection: KomgaCollection) : KomgaLevel
}

/**
 * A Komga server's libraries, and inside them series, books, read lists and collections.
 * iOS's `KomgaBrowserView` is the twin.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun KomgaBrowserScreen(
    page: KomgaSourcePage,
    store: KomgaProgressStore,
    progress: ProgressStore?,
    queue: DownloadQueue?,
    level: KomgaLevel,
    onLevel: (KomgaLevel) -> Unit,
    onOpen: (Publication, String) -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current
    val client = remember(page.address) { KomgaClient(page.address) }
    val title = when (level) {
        KomgaLevel.Libraries -> page.title
        is KomgaLevel.Library -> level.library.name
        is KomgaLevel.Detail -> level.series.title
        KomgaLevel.ReadLists -> stringResource(R.string.komga_read_lists)
        KomgaLevel.Collections -> stringResource(R.string.komga_collections)
        is KomgaLevel.ReadList -> level.list.name
        is KomgaLevel.Collection -> level.collection.name
    }

    Scaffold(
        containerColor = palette.surfaceCanvas,
        topBar = {
            TopAppBar(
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
        },
    ) { insets ->
        val body = Modifier.fillMaxSize().padding(insets)
        val edges = PaddingValues(StoryArcSpace.gutter)
        val books = KomgaBookContext(page, client, store, progress, queue, onOpen)
        when (level) {
            KomgaLevel.Libraries -> KomgaLibraries(page, client, store, progress, onLevel, body, edges)

            is KomgaLevel.Library -> KomgaSeriesGrid(
                pager = remember(client, level) {
                    KomgaPager<KomgaSeries>({ it.id }) { client.series(level.library.id, it) }
                },
                client = client, name = page.title, onOpen = { onLevel(KomgaLevel.Detail(it)) },
                modifier = body, contentPadding = edges,
            )

            is KomgaLevel.Collection -> KomgaSeriesGrid(
                pager = remember(client, level) {
                    KomgaPager<KomgaSeries>({ it.id }) { client.collectionSeries(level.collection.id, it) }
                },
                client = client, name = page.title, onOpen = { onLevel(KomgaLevel.Detail(it)) },
                modifier = body, contentPadding = edges, lists = true,
            )

            is KomgaLevel.Detail -> KomgaBookList(
                pager = remember(client, level) {
                    KomgaPager({ it.id }) { client.books(level.series.id, it) }
                },
                context = books, seriesName = level.series.title, summary = level.series.metadata.summary,
                modifier = body, contentPadding = edges,
            )

            is KomgaLevel.ReadList -> KomgaBookList(
                pager = remember(client, level) {
                    KomgaPager({ it.id }) { client.readListBooks(level.list.id, it) }
                },
                context = books, seriesName = null, summary = level.list.summary,
                modifier = body, contentPadding = edges, lists = true,
            )

            KomgaLevel.ReadLists -> KomgaShelfRows(
                pager = remember(client) { KomgaPager<KomgaReadList>({ it.id }) { client.readLists(it) } },
                name = { it.name }, source = page.title, onOpen = { onLevel(KomgaLevel.ReadList(it)) },
                modifier = body, contentPadding = edges,
            )

            KomgaLevel.Collections -> KomgaShelfRows(
                pager = remember(client) { KomgaPager<KomgaCollection>({ it.id }) { client.collections(it) } },
                name = { it.name }, source = page.title, onOpen = { onLevel(KomgaLevel.Collection(it)) },
                modifier = body, contentPadding = edges,
            )
        }
    }
}

@Composable
private fun KomgaLibraries(
    page: KomgaSourcePage,
    client: KomgaClient,
    store: KomgaProgressStore,
    progress: ProgressStore?,
    onLevel: (KomgaLevel) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current
    var libraries by remember(client) { mutableStateOf<List<KomgaLibrary>>(emptyList()) }
    var failure by remember(client) { mutableStateOf<String?>(null) }
    var loaded by remember(client) { mutableStateOf(false) }

    LaunchedEffect(client) {
        runCatching { client.libraries() }
            .onSuccess {
                libraries = it
                // Reaching the server is the "next successful connection" a held write waits for.
                KomgaSync.flush(page.id, page.address, store, progress)
            }
            .onFailure { failure = KomgaMessage.of(context, it, page.title) }
        loaded = true
    }

    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        failure?.let { message ->
            item(key = "failure") {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary,
                    modifier = Modifier.padding(bottom = StoryArcSpace.md),
                )
            }
        }
        if (libraries.isNotEmpty()) {
            item(key = "libraries") {
                Text(
                    text = stringResource(R.string.komga_libraries),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textSecondary,
                )
            }
        }
        items(libraries.size, key = { libraries[it].id }) { index ->
            val library = libraries[index]
            if (library.unavailable) {
                KomgaRow(library.name, stringResource(R.string.komga_library_unavailable), onClick = null)
            } else {
                KomgaRow(library.name, null) { onLevel(KomgaLevel.Library(library)) }
            }
        }
        if (loaded && failure == null) {
            item(key = "readLists") {
                KomgaRow(stringResource(R.string.komga_read_lists), null) { onLevel(KomgaLevel.ReadLists) }
            }
            item(key = "collections") {
                KomgaRow(stringResource(R.string.komga_collections), null) { onLevel(KomgaLevel.Collections) }
            }
        }
    }
}

/** One tappable row. Greyed, and not tappable, when there is no action. */
@Composable
internal fun KomgaRow(text: String, trailing: String?, onClick: (() -> Unit)?) {
    val palette = LocalStoryArcPalette.current
    androidx.compose.foundation.layout.Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .defaultMinSize(minHeight = MIN_TOUCH_TARGET)
            .padding(vertical = StoryArcSpace.xs),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (onClick != null) palette.textPrimary else palette.textSecondary,
            modifier = Modifier.weight(1f),
        )
        trailing?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary) }
    }
}

/** A paged list of series as covers: a library's, or a collection's. */
@Composable
private fun KomgaSeriesGrid(
    pager: KomgaPager<KomgaSeries>,
    client: KomgaClient,
    name: String,
    onOpen: (KomgaSeries) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
    lists: Boolean = false,
) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current
    LaunchedEffect(pager) { if (!pager.hasLoaded) pager.loadNext() }
    LazyVerticalGrid(
        columns = rememberCoverColumns(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.md),
        verticalArrangement = Arrangement.spacedBy(StoryArcSpace.md),
        modifier = modifier,
    ) {
        pager.failure?.let { error ->
            item(key = "failure", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = if (lists) KomgaMessage.ofLists(context, error, name) else KomgaMessage.of(context, error, name),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary,
                )
            }
        }
        if (pager.hasLoaded && pager.items.isEmpty() && pager.failure == null) {
            item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.kavita_empty), color = palette.textSecondary)
            }
        }
        items(pager.items, key = { it.id }) { series -> KomgaSeriesCell(series, client) { onOpen(series) } }
        if (pager.hasMore && pager.failure == null) {
            item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                LaunchedEffect(pager.items.size) { pager.loadNext() }
                Box(Modifier.fillMaxWidth().padding(StoryArcSpace.sm))
            }
        }
    }
}

@Composable
private fun KomgaSeriesCell(series: KomgaSeries, client: KomgaClient, onOpen: () -> Unit) {
    val palette = LocalStoryArcPalette.current
    val cover = rememberRemoteCover(series.id, rememberCoverPixels()) { client.seriesCover(series.id) }
    val spoken = series.title + ", " +
        stringResource(R.string.komga_series_read, series.booksReadCount, series.booksCount)
    Column(
        verticalArrangement = Arrangement.spacedBy(StoryArcSpace.xs),
        modifier = Modifier.clickable(onClick = onOpen).semantics(mergeDescendants = true) { contentDescription = spoken },
    ) {
        Surface(
            color = palette.surfaceRaised,
            shape = RoundedCornerShape(StoryArcRadius.md),
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
        ) {
            if (cover != null) {
                Image(
                    bitmap = cover.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(StoryArcRadius.md)),
                )
            } else {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Text(
                        text = series.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = StoryArcSpace.sm),
                    )
                }
            }
        }
        Text(
            text = series.title,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (series.booksCount > 0 && series.booksReadCount > 0) {
            LinearProgressIndicator(
                progress = { series.booksReadCount.toFloat() / series.booksCount },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Read lists or collections as rows. A 404 here says this server cannot list them, at this screen only. */
@Composable
private fun <T> KomgaShelfRows(
    pager: KomgaPager<T>,
    name: (T) -> String,
    source: String,
    onOpen: (T) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current
    LaunchedEffect(pager) { if (!pager.hasLoaded) pager.loadNext() }
    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        pager.failure?.let { error ->
            item(key = "failure") {
                Text(KomgaMessage.ofLists(context, error, source), color = palette.textPrimary)
            }
        }
        if (pager.hasLoaded && pager.items.isEmpty() && pager.failure == null) {
            item(key = "empty") { Text(stringResource(R.string.kavita_empty), color = palette.textSecondary) }
        }
        items(pager.items.size) { index ->
            val each = pager.items[index]
            KomgaRow(name(each), null) { onOpen(each) }
        }
        if (pager.hasMore && pager.failure == null) {
            item(key = "more") {
                LaunchedEffect(pager.items.size) { pager.loadNext() }
            }
        }
    }
}

internal fun komgaSourceId(page: KomgaSourcePage): UUID? = runCatching { UUID.fromString(page.id) }.getOrNull()
