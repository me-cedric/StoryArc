package app.storyarc.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.WebDavAddress
import app.storyarc.core.catalogue.WebDavClient
import app.storyarc.core.catalogue.WebDavEntry
import app.storyarc.core.catalogue.WebDavError
import app.storyarc.core.designsystem.control.MIN_TOUCH_TARGET
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.model.NaturalOrder
import app.storyarc.core.model.Publication
import app.storyarc.core.smb.SmbEntry
import java.util.UUID

/**
 * A WebDAV folder, browsed folder by folder: the folders to go into, and the publications to
 * open. A file is read where it lies, by the ranged reader that already sends this source's
 * credential. A PDF, which `PdfRenderer` wants whole, is taken from the library page, as any
 * `https` row is. iOS's `WebDavBrowserView` is its twin.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun WebDavBrowserScreen(
    page: WebDavPage,
    path: String,
    pins: CertificatePins,
    onEnter: (String) -> Unit,
    onOpen: (Publication, String) -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalStoryArcPalette.current
    var rows by remember(path) { mutableStateOf<List<WebDavBrowsing.Row>>(emptyList()) }
    var failure by remember(path) { mutableStateOf<Int?>(null) }

    LaunchedEffect(path) {
        runCatching { WebDavClient(page.address, pins).list(path) }
            .onSuccess {
                rows = WebDavBrowsing.rows(it, UUID.fromString(page.id), page.address, path)
                failure = null
            }
            .onFailure { failure = (it as? WebDavError)?.messageRes() ?: R.string.webdav_error_host_unreachable }
    }

    Scaffold(
        containerColor = palette.surfaceCanvas,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = path.substringAfterLast('/').takeIf { path != page.address.rootPath && it.isNotEmpty() }
                            ?: page.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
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
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(insets),
            contentPadding = PaddingValues(StoryArcSpace.gutter),
        ) {
            failure?.let { message ->
                item {
                    Text(
                        text = stringResource(message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                    )
                }
            }
            items(rows, key = { it.entry.path }) { row ->
                val publication = (row as? WebDavBrowsing.Row.File)?.publication
                val openable = publication?.isOpenable != false
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.sm),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = openable) {
                            when (row) {
                                is WebDavBrowsing.Row.Folder -> onEnter(row.entry.path)
                                is WebDavBrowsing.Row.File -> onOpen(row.publication, row.url)
                            }
                        }
                        .defaultMinSize(minHeight = MIN_TOUCH_TARGET)
                        .padding(vertical = StoryArcSpace.xs)
                        .semantics(mergeDescendants = true) { contentDescription = row.entry.name },
                ) {
                    Icon(
                        imageVector = if (row is WebDavBrowsing.Row.Folder) {
                            Icons.Filled.Folder
                        } else {
                            Icons.AutoMirrored.Filled.MenuBook
                        },
                        contentDescription = null,
                        tint = palette.textSecondary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(row.entry.name, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
                        if (!openable) {
                            Text(
                                text = stringResource(R.string.library_cell_cannot_open),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * What a folder listing shows: the folders first, then the files this app can name as a
 * publication. A file of another kind is not drawn. Pure, so a JVM test asserts it.
 */
internal object WebDavBrowsing {
    sealed interface Row {
        val entry: WebDavEntry

        data class Folder(override val entry: WebDavEntry) : Row

        data class File(override val entry: WebDavEntry, val publication: Publication, val url: String) : Row
    }

    private val byName = Comparator<WebDavEntry> { a, b -> NaturalOrder.compare(a.name, b.name) }

    fun rows(entries: List<WebDavEntry>, sourceId: UUID, address: WebDavAddress, folder: String): List<Row> {
        val folders = entries.filter { it.isDirectory }.sortedWith(byName).map { Row.Folder(it) }
        val files = entries.filter { !it.isDirectory }.sortedWith(byName).mapNotNull { entry ->
            val url = address.url(entry.path)
            val shared = SmbEntry(name = entry.name, path = entry.path, isDirectory = false, length = entry.length)
            SmbContributor.publication(sourceId, shared, url, folder)?.let { Row.File(entry, it, url) }
        }
        return folders + files
    }
}
