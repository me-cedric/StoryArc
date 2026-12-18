package app.storyarc.feature.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.storyarc.core.audiobookshelf.AbsError
import app.storyarc.core.audiobookshelf.AbsItem
import app.storyarc.core.audiobookshelf.AbsLibrary
import app.storyarc.core.audiobookshelf.AudiobookshelfClient
import app.storyarc.core.designsystem.control.MIN_TOUCH_TARGET
import app.storyarc.core.designsystem.cover.rememberRemoteCover
import app.storyarc.core.designsystem.format.clock
import app.storyarc.core.designsystem.navigation.StoryArcLoadingIndicator
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcRadius
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.model.Publication
import app.storyarc.core.persistence.ProgressStore
import java.util.UUID
import kotlinx.coroutines.launch

/** Where in an Audiobookshelf server the reader is. Each level is a screen on the stack. */
sealed interface AudiobookshelfLevel {
    data object Libraries : AudiobookshelfLevel
    data class Books(val library: AbsLibrary) : AudiobookshelfLevel
    data class Detail(val item: AbsItem) : AudiobookshelfLevel
}

/** The one sentence a failure becomes. A refused token asks for a new sign-in; anything else is grey. */
internal object AudiobookshelfMessage {
    fun of(context: android.content.Context, error: Throwable, source: String): String = when (error) {
        is AbsError.Refused -> context.getString(R.string.source_unauthorized_refused_body, source)
        else -> context.getString(R.string.source_offline_body, source)
    }
}

/**
 * An Audiobookshelf server's book libraries, the books in each, and one book with its chapters
 * and files. iOS's `AudiobookshelfBrowserView` is the twin.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AudiobookshelfBrowserScreen(
    page: AudiobookshelfSourcePage,
    progress: ProgressStore?,
    queue: DownloadQueue?,
    session: AudiobookshelfSession,
    client: AudiobookshelfClient,
    level: AudiobookshelfLevel,
    onLevel: (AudiobookshelfLevel) -> Unit,
    onOpen: (Publication, String) -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalStoryArcPalette.current
    val title = when (level) {
        AudiobookshelfLevel.Libraries -> page.title
        is AudiobookshelfLevel.Books -> level.library.name
        is AudiobookshelfLevel.Detail -> level.item.title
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
        when (level) {
            AudiobookshelfLevel.Libraries -> AudiobookshelfLibraries(page, client, onLevel, body, edges)
            is AudiobookshelfLevel.Books -> AudiobookshelfBooks(page, client, level.library, onLevel, body, edges)
            is AudiobookshelfLevel.Detail -> AudiobookshelfDetail(
                page, client, level.item, progress, queue, session, onOpen, body, edges,
            )
        }
    }
}

@Composable
private fun AudiobookshelfLibraries(
    page: AudiobookshelfSourcePage,
    client: AudiobookshelfClient,
    onLevel: (AudiobookshelfLevel) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current
    var libraries by remember(client) { mutableStateOf<List<AbsLibrary>>(emptyList()) }
    var failure by remember(client) { mutableStateOf<String?>(null) }
    var loaded by remember(client) { mutableStateOf(false) }
    LaunchedEffect(client) {
        runCatching { client.libraries(page.account) }
            .onSuccess { libraries = it }
            .onFailure { failure = AudiobookshelfMessage.of(context, it, page.title) }
        loaded = true
    }
    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        failure?.let { message -> item(key = "failure") { Text(message, color = palette.textPrimary) } }
        if (loaded && failure == null && libraries.isEmpty()) {
            item(key = "empty") { Text(stringResource(R.string.audiobookshelf_no_libraries), color = palette.textSecondary) }
        }
        items(libraries, key = { it.id }) { library ->
            KomgaRow(library.name, null) { onLevel(AudiobookshelfLevel.Books(library)) }
        }
    }
}

@Composable
private fun AudiobookshelfBooks(
    page: AudiobookshelfSourcePage,
    client: AudiobookshelfClient,
    library: AbsLibrary,
    onLevel: (AudiobookshelfLevel) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current
    var books by remember(library) { mutableStateOf<List<AbsItem>>(emptyList()) }
    var total by remember(library) { mutableStateOf(Int.MAX_VALUE) }
    var failure by remember(library) { mutableStateOf<String?>(null) }
    var loaded by remember(library) { mutableStateOf(false) }
    var next by remember(library) { mutableStateOf(0) }

    suspend fun more() {
        runCatching { client.items(page.account, library.id, next) }
            .onSuccess { answer ->
                val known = books.map { it.id }.toSet()
                books = books + answer.results.filter { it.id !in known }
                total = answer.total
                // An empty page ends the list, whatever total the server said.
                if (answer.results.isEmpty()) total = books.size
                next += 1
                failure = null
            }
            .onFailure { failure = AudiobookshelfMessage.of(context, it, page.title) }
        loaded = true
    }
    LaunchedEffect(library) { if (!loaded) more() }

    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        failure?.let { message -> item(key = "failure") { Text(message, color = palette.textPrimary) } }
        if (loaded && failure == null && books.isEmpty()) {
            item(key = "empty") { Text(stringResource(R.string.kavita_empty), color = palette.textSecondary) }
        }
        items(books, key = { it.id }) { book ->
            AudiobookshelfBookRow(page, client, book) { onLevel(AudiobookshelfLevel.Detail(book)) }
        }
        if (failure == null && books.size < total) {
            item(key = "more") {
                LaunchedEffect(books.size) { more() }
                Box(Modifier.fillMaxWidth().padding(StoryArcSpace.sm))
            }
        }
    }
}

@Composable
private fun AudiobookshelfBookRow(
    page: AudiobookshelfSourcePage,
    client: AudiobookshelfClient,
    book: AbsItem,
    onOpen: () -> Unit,
) {
    val palette = LocalStoryArcPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.md),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .defaultMinSize(minHeight = MIN_TOUCH_TARGET)
            .padding(vertical = StoryArcSpace.xs),
    ) {
        AudiobookshelfCover(page, client, book.id, Modifier.size(width = 48.dp, height = 72.dp))
        Column(Modifier.weight(1f)) {
            Text(book.title, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val line = listOfNotNull(book.author, book.narrator, book.media.duration?.let { clock((it * 1000).toLong()) })
                .joinToString(" \u00b7 ")
            if (line.isNotEmpty()) {
                Text(line, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun AudiobookshelfCover(page: AudiobookshelfSourcePage, client: AudiobookshelfClient, id: String, modifier: Modifier) {
    val palette = LocalStoryArcPalette.current
    val cover = rememberRemoteCover(id, rememberCoverPixels()) { client.cover(page.account, id) }
    Surface(color = palette.surfaceRaised, shape = RoundedCornerShape(StoryArcRadius.md), modifier = modifier) {
        if (cover != null) {
            Image(
                bitmap = cover.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(StoryArcRadius.md)),
            )
        }
    }
}

@Composable
private fun AudiobookshelfDetail(
    page: AudiobookshelfSourcePage,
    client: AudiobookshelfClient,
    summary: AbsItem,
    progress: ProgressStore?,
    queue: DownloadQueue?,
    session: AudiobookshelfSession,
    onOpen: (Publication, String) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var item by remember(summary) { mutableStateOf(summary) }
    var notice by remember(summary) { mutableStateOf<String?>(null) }
    var working by remember(summary) { mutableStateOf(false) }
    val sourceId = runCatching { UUID.fromString(page.id) }.getOrNull()
    val notSent = stringResource(R.string.kavita_open_not_sent, page.title)
    val unreadable = stringResource(R.string.kavita_open_unreadable, page.title)

    // The listing holds no files and no chapters: the expanded item does.
    LaunchedEffect(summary) {
        runCatching { client.item(page.account, summary.id) }
            .onSuccess { item = it }
            .onFailure { notice = AudiobookshelfMessage.of(context, it, page.title) }
    }

    LazyColumn(modifier = modifier, contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(StoryArcSpace.sm)) {
        item(key = "head") {
            Row(horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.md)) {
                AudiobookshelfCover(page, client, summary.id, Modifier.size(width = 96.dp, height = 144.dp))
                Column(verticalArrangement = Arrangement.spacedBy(StoryArcSpace.xs)) {
                    Text(item.title, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                    item.author?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary) }
                    item.narrator?.let {
                        Text(stringResource(R.string.audiobookshelf_narrated_by, it), style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    }
                    item.media.duration?.let {
                        Text(clock((it * 1000).toLong()), style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    }
                }
            }
        }
        item(key = "listen") {
            Button(
                enabled = !working && queue != null && sourceId != null,
                onClick = {
                    val id = sourceId ?: return@Button
                    val downloads = queue ?: return@Button
                    working = true
                    notice = null
                    scope.launch {
                        val opening = AudiobookshelfOpening(context.applicationContext, page.account, id, downloads, progress, client, session)
                        when (val result = opening.fetch(item)) {
                            is AudiobookshelfOpening.Result.Opened -> onOpen(result.publication, result.path)
                            AudiobookshelfOpening.Result.NotSent -> notice = notSent
                            AudiobookshelfOpening.Result.Unreadable -> notice = unreadable
                        }
                        working = false
                    }
                },
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = MIN_TOUCH_TARGET),
            ) {
                if (working) StoryArcLoadingIndicator(modifier = Modifier.size(20.dp))
                Text(stringResource(if (working) R.string.audiobookshelf_downloading else R.string.audiobookshelf_listen))
            }
        }
        notice?.let { message -> item(key = "notice") { Text(message, color = palette.textPrimary) } }
        if (item.media.chapters.isNotEmpty()) {
            item(key = "chapters") {
                Text(stringResource(R.string.audiobookshelf_chapters), style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
            }
            items(item.media.chapters, key = { "c${it.id}" }) { chapter ->
                KomgaRow(chapter.title.ifBlank { stringResource(R.string.audiobookshelf_chapter) }, clock(((chapter.end - chapter.start) * 1000).toLong()), onClick = null)
            }
        }
        if (item.media.audioFiles.isNotEmpty()) {
            item(key = "files") {
                Text(stringResource(R.string.audiobookshelf_files), style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
            }
            items(item.media.audioFiles.sortedBy { it.index }, key = { "f${it.ino}" }) { file ->
                KomgaRow(file.metadata.filename, clock((file.duration * 1000).toLong()), onClick = null)
            }
        }
    }
}
