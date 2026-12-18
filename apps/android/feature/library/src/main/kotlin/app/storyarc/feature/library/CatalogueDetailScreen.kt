package app.storyarc.feature.library

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.storyarc.core.designsystem.control.OutlinedButton
import app.storyarc.core.designsystem.cover.rememberRemoteCover
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.storyarc.core.catalogue.CatalogueAcquisition
import app.storyarc.core.catalogue.OpdsAcquisition
import app.storyarc.core.catalogue.OpdsClient
import app.storyarc.core.catalogue.OpdsCredential
import app.storyarc.core.catalogue.OpdsEntry
import app.storyarc.core.catalogue.OpdsPageStream
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcRadius
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.format.PublicationAccess
import app.storyarc.core.format.PublicationIndexer
import app.storyarc.core.model.MetadataOrigin
import app.storyarc.core.model.Publication
import app.storyarc.core.model.PublicationFormat
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingAddress
import java.text.DateFormat
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * What a catalogue says about one publication, and every way it offers to get it.
 *
 * `opds-catalog`: the app "selects EPUB for reflowable reading and lets the user choose
 * another format from the publication detail screen". This is that screen. Until it existed
 * the choice lived in a long-press menu -- a place a reader has to already know about,
 * offering a decision with none of the context needed to make it.
 *
 * The art leads, per the project's rule that the artwork is the interface: the cover at a
 * size worth looking at, and the metadata under it in the order a reader asks for it. iOS's
 * `CatalogueDetailView` is the same screen.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CatalogueDetailScreen(
    entry: OpdsEntry,
    credential: OpdsCredential?,
    /** The page's client, so the cover comes down behind the same credential the feed did. */
    client: OpdsClient,
    queue: DownloadQueue,
    /**
     * The source this page belongs to, so a download from it is keyed the same way as one
     * from any other page sharing [queue] -- `offline-downloads` 1.1 made the queue an
     * app-level instance running downloads for every source at once.
     */
    sourceId: UUID?,
    onOpen: (Publication, String) -> Unit,
    onBack: () -> Unit = {},
) {
    val palette = LocalStoryArcPalette.current
    val downloads by queue.library.collectAsStateWithLifecycle()
    val isDownloaded = downloads.finished.any { it.id == queue.downloadId(entry.id, sourceId) }
    val active = downloads.pending
    val scope = rememberCoroutineScope()
    // The full-size cover, not the thumbnail the grid settled for -- decoded no larger
    // than the artwork it fills.
    val coverPixels = with(LocalDensity.current) { (ARTWORK_WIDTH * 1.5f).roundToPx() }
    val cover = rememberRemoteCover(entry.id, coverPixels) {
        (entry.cover ?: entry.thumbnail)?.let { client.bytes(it, credential) }
    }

    // The download the reader is being asked to spend mobile data on, if one is.
    var meteredAsk by remember(entry.id) { mutableStateOf<MeteredAsk?>(null) }

    val take: (OpdsAcquisition) -> Unit = { link ->
        // `offline-downloads`' *Overriding once*: pressing a format on a metered link is the
        // "explicitly downloads a specific publication" the scenario describes, so the
        // reader is asked, with the size, before their allowance is spent -- and the fetch
        // resumes from the dialog rather than from here.
        if (queue.needsMeteredConfirmation(entry, sourceId)) {
            meteredAsk = MeteredAsk(entry, link, queue.statedBytes(entry, sourceId))
        } else {
            scope.launch { openWhenReady(queue, entry, link, sourceId, onOpen) }
        }
    }

    MeteredConfirmation(
        ask = meteredAsk,
        onDismiss = { meteredAsk = null },
        onConfirm = { asked ->
            meteredAsk = null
            scope.launch {
                openWhenReady(
                    queue,
                    asked.entry,
                    asked.acquisition,
                    sourceId,
                    onOpen,
                    overridingMeteredConnection = true,
                )
            }
        },
    )

    Scaffold(
        containerColor = palette.surfaceCanvas,
        topBar = {
            TopAppBar(
                title = {
                    Text(text = entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        Column(modifier = Modifier.fillMaxSize().padding(insets)) {
            Column(
                verticalArrangement = Arrangement.spacedBy(StoryArcSpace.lg),
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(StoryArcSpace.gutter),
            ) {
                Artwork(entry, cover)

                Headline(entry, isDownloaded)

                CatalogueFormatChoice(
                    entry = entry,
                    isDownloaded = isDownloaded,
                    onTake = take,
                    onRead = { CatalogueAcquisition.best(entry)?.let(take) },
                    onStream = {
                        entry.pageStream?.let { stream ->
                            onOpen(streamedPublication(entry, stream), PageStreamAddress.make(stream))
                        }
                    },
                    onRemove = { queue.remove(queue.downloadId(entry.id, sourceId)) },
                )

                entry.summary?.takeIf { it.isNotBlank() }?.let { summary ->
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                    )
                }

                entry.updated?.let { updated ->
                    // Read through `LocalConfiguration`, which recomposes when the
                    // configuration changes: `settings-and-about` lets a reader
                    // override the language in place, and a date read off the
                    // context would still be in the old one.
                    val locale = LocalConfiguration.current.locales[0]
                    Text(
                        text = stringResource(
                            R.string.catalogue_detail_updated,
                            DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(updated),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textTertiary,
                    )
                }
            }

            active.firstOrNull()?.let { first ->
                DownloadBanner(
                    download = first,
                    others = active.size - 1,
                    onCancel = { queue.cancel(first.id) },
                    onResume = { queue.resume(first.id) },
                )
            }
        }
    }
}

/**
 * The cover, large, with the title standing in for one that never arrives.
 *
 * Capped rather than full-bleed: a 2:3 cover across a tablet is a cover nobody can see the
 * whole of without scrolling, and the metadata under it is the point of the screen.
 */
@Composable
private fun Artwork(entry: OpdsEntry, cover: Bitmap?) {
    val palette = LocalStoryArcPalette.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .widthIn(max = ARTWORK_WIDTH)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(StoryArcRadius.lg))
                // Decorative: the title is read out of the headline below, and a screen
                // reader announcing it twice reads as a stutter.
                .clearAndSetSemantics {},
        ) {
            if (cover != null) {
                Image(
                    bitmap = cover.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(StoryArcSpace.md),
                    )
                }
            }
        }
    }
}

/** Title, authors, series -- the publication's own metadata, as the feed reports it. */
@Composable
private fun Headline(entry: OpdsEntry, isDownloaded: Boolean) {
    val palette = LocalStoryArcPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(StoryArcSpace.xs)) {
        if (isDownloaded) {
            Text(
                text = stringResource(R.string.catalogue_entry_downloaded),
                style = MaterialTheme.typography.labelSmall,
                color = palette.accentText,
            )
        }

        Text(
            text = entry.title,
            style = MaterialTheme.typography.headlineSmall,
            color = palette.textPrimary,
        )

        if (entry.authors.isNotEmpty()) {
            Text(
                text = localizedList(entry.authors),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary,
            )
        }

        // Written rather than localised: a series name and a number joined by a hash is the
        // same in every language this app speaks.
        //
        // Through `seriesLine`, which withholds it when it only repeats the title above. Most
        // feeds are generated from filenames, so most entries already read `Harbour Lights #1`
        // as their *title* — and this line said it a second time on every one of them. iOS's
        // `SeriesLine.swift` names this exact case; Android had no equivalent until 2026-09-05.
        seriesLine(entry)?.let { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.labelMedium,
                color = palette.textTertiary,
            )
        }
    }
}

/**
 * Every way this catalogue offers a publication, as a choice rather than a menu.
 *
 * `opds-catalog` names two things this has to do at once. It "selects EPUB for reflowable
 * reading and lets the user choose another format", so the default is one press and the
 * alternatives are visible without hunting; and where nothing is readable the entry is
 * "listed but marked unreadable, naming the formats offered", so the refusal names what was
 * on offer rather than leaving a dead screen.
 */
@Composable
internal fun CatalogueFormatChoice(
    entry: OpdsEntry,
    isDownloaded: Boolean,
    onTake: (OpdsAcquisition) -> Unit,
    onRead: () -> Unit,
    onStream: () -> Unit,
    onRemove: () -> Unit,
) {
    val palette = LocalStoryArcPalette.current
    val offered = CatalogueAcquisition.readable(entry)
    val unreadable = CatalogueAcquisition.unreadable(entry)
    val unsupported = CatalogueAcquisition.unsupported(entry)

    var confirmingRemove by remember { mutableStateOf(false) }
    if (confirmingRemove) {
        AlertDialog(
            onDismissRequest = { confirmingRemove = false },
            title = { Text(stringResource(R.string.download_remove_title)) },
            text = { Text(stringResource(R.string.download_remove_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingRemove = false
                    onRemove()
                }) {
                    Text(
                        text = stringResource(R.string.downloads_remove),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingRemove = false }) {
                    Text(stringResource(R.string.shelves_cancel))
                }
            },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(StoryArcSpace.md)) {
        if (entry.pageStream != null) {
            OutlinedButton(onClick = onStream, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.catalogue_detail_read_streamed))
            }
        }

        if (offered.isNotEmpty()) {
            Button(onClick = onRead, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.catalogue_detail_read))
            }

            if (isDownloaded) {
                OutlinedButton(onClick = { confirmingRemove = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.downloads_remove))
                }
            }

            Text(
                text = stringResource(R.string.catalogue_detail_formats),
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
            )

            offered.forEachIndexed { position, link ->
                FormatRow(link, isDefault = position == 0) { onTake(link) }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(StoryArcSpace.xs)) {
            if (unreadable.isNotEmpty()) {
                Text(
                    text = stringResource(
                        R.string.catalogue_entry_unreadable,
                        localizedList(unreadable),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary,
                )
            }

            // `opds-catalog`: a borrow or an OPDS-LCP flow makes the app "state that the
            // acquisition type is not supported rather than failing silently". One line per
            // kind, because a catalogue that offers both a loan and a purchase has refused
            // the reader twice for two different reasons.
            unsupported.forEach { kind ->
                Text(
                    text = stringResource(
                        R.string.catalogue_detail_unsupported,
                        stringResource(kind.nameResource()),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary,
                )
            }

            if (offered.isEmpty() && unreadable.isEmpty() && unsupported.isEmpty() &&
                entry.pageStream == null
            ) {
                Text(
                    text = stringResource(R.string.catalogue_entry_no_download),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary,
                )
            }
        }
    }
}

/** One format, said to be the default where it is the one a press would take. */
@Composable
private fun FormatRow(link: OpdsAcquisition, isDefault: Boolean, onTake: () -> Unit) {
    val palette = LocalStoryArcPalette.current
    Surface(
        color = palette.surfaceRaised,
        shape = RoundedCornerShape(StoryArcRadius.md),
        onClick = onTake,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(StoryArcSpace.md),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = PublicationFormat.ofMediaType(link.mediaType)?.displayName
                        ?: link.mediaType,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                )
                if (isDefault) {
                    Text(
                        text = stringResource(R.string.catalogue_detail_default),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                    )
                }
            }
        }
    }
}

/** How an acquisition the app refuses is named in the sentence that refuses it. */
private fun OpdsAcquisition.Kind.nameResource(): Int = when (this) {
    OpdsAcquisition.Kind.BORROW -> R.string.catalogue_acquire_kind_borrow
    OpdsAcquisition.Kind.BUY -> R.string.catalogue_acquire_kind_buy
    OpdsAcquisition.Kind.SUBSCRIBE -> R.string.catalogue_acquire_kind_subscribe
    OpdsAcquisition.Kind.OPEN,
    OpdsAcquisition.Kind.DIRECT,
    OpdsAcquisition.Kind.SAMPLE,
    OpdsAcquisition.Kind.INDIRECT,
    -> R.string.catalogue_acquire_kind_indirect
}

/**
 * Waits for a download and opens it.
 *
 * Separate from the press so the press returns immediately: `offline-downloads` wants a
 * publication that is still downloading to be openable, and a handler that blocks is a
 * handler nothing else can happen during. An already-downloaded publication opens from disk,
 * which also means it opens with no network at all.
 */
internal suspend fun openWhenReady(
    queue: DownloadQueue,
    entry: OpdsEntry,
    link: OpdsAcquisition,
    sourceId: UUID?,
    onOpen: (Publication, String) -> Unit,
    /**
     * The reader has already been asked and agreed. Only ever true on the way back from
     * [MeteredConfirmation], which is what keeps the grant to the one publication it was
     * given for.
     */
    overridingMeteredConnection: Boolean = false,
) {
    if (openStreamed(queue, entry, link, sourceId, onOpen, overridingMeteredConnection)) return
    val file = queue.downloaded(entry, sourceId)
        ?: queue.fetch(entry, link, overridingMeteredConnection, sourceId)
        ?: return
    runCatching { PublicationIndexer.index(file, catalogueSeries = entry.series) }
        .getOrNull()
        ?.let { onOpen(it, file.absolutePath) }
}

/**
 * Enqueues and opens straight from the acquisition address, for a format whose decoder can
 * read from a source rather than a file.
 *
 * `offline-downloads`' *Reading while downloading*: the rule [PublicationDetailScreen]
 * already applies through [ReadingAddress], asked here before anything has a local file to
 * open at all. Returns false -- leaving the blocking fetch in [openWhenReady] to run -- for
 * a format that needs a file, or when the stream cannot be opened.
 */
private suspend fun openStreamed(
    queue: DownloadQueue,
    entry: OpdsEntry,
    link: OpdsAcquisition,
    sourceId: UUID?,
    onOpen: (Publication, String) -> Unit,
    overridingMeteredConnection: Boolean,
): Boolean {
    if (queue.downloaded(entry, sourceId) != null) return false
    if (!catalogueReadsWhereItLies(PublicationFormat.ofMediaType(link.mediaType))) return false
    queue.enqueue(entry, link, overridingMeteredConnection, sourceId)
    val id = queue.downloadId(entry.id, sourceId)
    val address = ReadingAddress.of(
        local = null,
        transfer = queue.library.value[id],
        readsWhereItLies = true,
    ) ?: return false
    val publication = runCatching {
        val source = PublicationAccess.remoteSource(address) ?: return@runCatching null
        PublicationIndexer.index(
            source = source,
            name = entry.title,
            identity = PublicationIdentity(normalizedPath = address),
            seriesHint = entry.series,
        )
    }.getOrNull() ?: return false
    onOpen(publication, address)
    return true
}

/**
 * The publication a page stream opens as. Nothing is queued and nothing is written to disk; the
 * identity is the stream's own address.
 */
private fun streamedPublication(entry: OpdsEntry, stream: OpdsPageStream) = Publication(
    identity = PublicationIdentity(normalizedPath = PageStreamAddress.make(stream)),
    format = PublicationFormat.CBZ,
    displayTitle = entry.title,
    series = entry.series,
    authors = entry.authors,
    summary = entry.summary,
    origin = MetadataOrigin.INFERRED,
    pageCount = stream.count,
)

/** How wide the artwork is drawn; the cover is decoded for this and no more. */
private val ARTWORK_WIDTH = 240.dp
