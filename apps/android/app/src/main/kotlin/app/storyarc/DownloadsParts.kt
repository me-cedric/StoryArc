package app.storyarc

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import app.storyarc.core.designsystem.control.TextButton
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import app.storyarc.core.designsystem.cover.CoverlessWell
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcRadius
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.model.Download
import app.storyarc.core.model.Publication
import app.storyarc.feature.library.DownloadFailureWords
import app.storyarc.feature.library.DownloadQueueProgress

/** The proportions of a comic cover, near enough for every publisher. */
private const val COVER_ASPECT = 2f / 3f

/**
 * What the cover is decoded at, rather than the drawn width.
 *
 * The cell is sized by the grid, and a decode keyed on a measured width would be re-run on
 * every reflow — a rotation would re-inflate every archive on the shelf.
 */
private const val COVER_PIXELS = 512

/**
 * One publication on this device, drawn as the library draws it.
 *
 * The artwork is the interface, so removal is a long press rather than a control on every
 * cell: a delete glyph on each cover is chrome competing with the thing it sits on, and this
 * screen is read far more often than it is pruned.
 *
 * Its own cell rather than `feature/library`'s, for the same reason [HomeDestination]'s is:
 * the library's `CoverGrid` is internal to that module and carries a selection model, a
 * match-group layout and a bulk-action path that none of them belong here. The three rules
 * that matter are held here as they are held there — a 4 dp radius because a comic cover is
 * printed stock, letterboxing onto `surfaceSunken` rather than cropping the artwork, and the
 * well that stands in for artwork that does not exist.
 *
 * The first two are `design.md`'s and were copied. The third could not be: it was written
 * inside `CoverGrid`'s private cell, so this file simply did without it and drew an empty
 * box. It is `:core:designsystem`'s `CoverlessWell` now, and this cell asks — the same move,
 * and the same reason, as `rememberCoverColumns`.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun OnDeviceCover(
    publication: Publication,
    /**
     * Where the artwork comes from, as a function rather than as the view model that holds it.
     *
     * `:feature:library`'s `HomeCoverArt` — the cell this one is deliberately the twin of —
     * already takes its cover this way, and the reason applies here with more force: the
     * branch that matters is the one taken when this answers `null`, and that is a state a
     * test can hand over in one line while a `LibraryViewModel` is an `AndroidViewModel` a
     * test would have to construct. This cell reads nothing else off the model, so nothing
     * else is worth carrying. `DownloadsCoverlessWellTest` is what the change buys.
     */
    cover: suspend (Publication, Int) -> Bitmap?,
    onOpen: () -> Unit,
    /** Null when this is not something the app put here, and so not its to delete. */
    onRemove: (() -> Unit)?,
) {
    val palette = LocalStoryArcPalette.current
    var artwork by remember(publication.id) { mutableStateOf<Bitmap?>(null) }
    var isOffering by remember(publication.id) { mutableStateOf(false) }
    LaunchedEffect(publication.id) { artwork = cover(publication, COVER_PIXELS) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onOpen,
                onLongClickLabel = stringResource(R.string.downloads_remove_action, publication.displayTitle),
                onLongClick = { if (onRemove != null) isOffering = true },
            ),
        verticalArrangement = Arrangement.spacedBy(StoryArcSpace.sm),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(COVER_ASPECT)
                .clip(RoundedCornerShape(StoryArcRadius.cover))
                .background(palette.surfaceSunken),
            contentAlignment = Alignment.Center,
        ) {
            val art = artwork
            if (art != null) {
                Image(
                    bitmap = art.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                // The third rule this cell holds as the library holds it, and the one it
                // was missing. There was no else branch here at all, so a publication with
                // no artwork was a bare `surfaceSunken` rectangle — on a shelf whose own
                // requirement, `offline-downloads`' "Everything on this device", asks for
                // "the same grid, the same cells" as the library. A cell that says nothing
                // about the book it stands for is not the same cell.
                //
                // Task 16.8: the well no longer repeats the title — the caption at the foot
                // of the column already states it, both to the eye and, since the well
                // clears its own semantics, to TalkBack. The format's own glyph and name are
                // what the well adds.
                CoverlessWell(format = publication.format)
            }

            DropdownMenu(expanded = isOffering, onDismissRequest = { isOffering = false }) {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                R.string.downloads_remove_action,
                                publication.displayTitle,
                            ),
                        )
                    },
                    onClick = {
                        isOffering = false
                        onRemove?.invoke()
                    },
                )
            }
        }
        Text(
            text = publication.displayTitle,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * One transfer: what it is, where it has got to, and what a reader can do to it.
 *
 * Deliberately not a cover. A transfer is not a book yet — it has no artwork on this device
 * to draw — and giving it a cell the size of a finished publication is how a downloads
 * screen turns back into the queue inspector this destination exists to stop being.
 *
 * **Stop, reorder, pause and resume, all through the one app-level queue.**
 * `offline-downloads`' second requirement asks for "per-item and global pause, resume,
 * cancel" together. `host.dependencies.queue` -- dl-core 1.1's one instance every screen
 * shares -- is reachable from here, which is what makes pause and resume honest controls
 * now rather than ones that would write "paused" into a record a different queue kept
 * fetching.
 *
 * **Except on a failure, where the verb was wrong.** A transfer that has already stopped
 * cannot be stopped, and this row's only control was *Stop* — under a line reading "Failed
 * after 3 attempts". `offline-downloads` asks a failed download for "a plain-language reason
 * and a retry action", and the reason was here without the action. So a failed row offers
 * *Retry* first and *Remove download* beside it, which is the rule
 * `:feature:library`'s `DownloadBanner` already followed one screen away.
 *
 * **A paused row offers Resume rather than Pause**, whatever paused it — the reader, a
 * metered connection or low space — the same as `DownloadBanner` already offers a retry for
 * any of the three. Asking to resume a row still held for Wi-Fi or space re-queues it and
 * lets `pump()` pause it again on its own, which is the same honest round trip a reader's
 * own retry on a failed row makes.
 */
@Composable
internal fun DownloadQueueRow(
    download: Download,
    canReorder: Boolean,
    onReorder: (Boolean) -> Unit,
    /** Holds this row where it is. Shown only for a queued or running download. */
    onPause: () -> Unit,
    /** Puts this row back in the queue. Shown only for a paused download. */
    onResume: () -> Unit,
    onStop: () -> Unit,
    /** Puts a failed transfer back in the queue. Never called for any other state. */
    onRetry: () -> Unit,
) {
    val palette = LocalStoryArcPalette.current
    val hasFailed = download.state is Download.State.Failed
    val isHeld = download.state is Download.State.Paused
    // At the accessibility font scales the title and its three controls cannot share a
    // line: the title is squeezed to a couple of characters while *Stop* takes half the
    // row. Above the threshold the row becomes two. iOS makes the same split at
    // `dynamicTypeSize.isAccessibilitySize`.
    //
    // A failed or held row splits at every scale, because it carries two word-length
    // buttons rather than one and the wider of the two is four times the width of *Stop* in
    // every language this app speaks. It is the tallest row on the screen anyway — a reason
    // sits under it — so the second line costs nothing it was not already spending.
    val isStacked = hasFailed || isHeld || LocalDensity.current.fontScale >= 1.5f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(StoryArcRadius.md))
            .background(palette.surfaceRaised)
            .padding(StoryArcSpace.md),
        verticalArrangement = Arrangement.spacedBy(StoryArcSpace.xs),
    ) {
        val title = @Composable { modifier: Modifier ->
            Text(
                text = download.title,
                style = MaterialTheme.typography.bodyLarge,
                color = palette.textPrimary,
                maxLines = if (isStacked) 3 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = modifier,
            )
        }
        val controls = @Composable {
            // One primary action; the rest sit in a menu, as on a Settings source row.
            when {
                hasFailed -> TextButton(onClick = onRetry) { Text(stringResource(R.string.downloads_retry)) }
                isHeld -> TextButton(onClick = onResume) { Text(stringResource(R.string.downloads_resume)) }
                else -> TextButton(onClick = onPause) { Text(stringResource(R.string.downloads_pause)) }
            }
            var isMenuOpen by remember { mutableStateOf(false) }
            val error = MaterialTheme.colorScheme.error
            Box {
                IconButton(onClick = { isMenuOpen = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.downloads_menu_more, download.title),
                        tint = palette.textSecondary,
                    )
                }
                DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
                    if (canReorder) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.downloads_move_earlier, download.title)) },
                            leadingIcon = { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null) },
                            onClick = { isMenuOpen = false; onReorder(false) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.downloads_move_later, download.title)) },
                            leadingIcon = { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null) },
                            onClick = { isMenuOpen = false; onReorder(true) },
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (hasFailed || isHeld) R.string.downloads_remove else R.string.downloads_stop,
                                ),
                                color = error,
                            )
                        },
                        onClick = { isMenuOpen = false; onStop() },
                    )
                }
            }
        }

        if (isStacked) {
            title(Modifier.fillMaxWidth())
            Row(
                horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) { controls() }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                title(Modifier.weight(1f))
                controls()
            }
        }

        when (val state = download.state) {
            // The reason, in the reader's words, and how many times it was tried — the
            // "plain-language reason" half of `offline-downloads`' Failure scenario. The
            // "retry action" half is the button above, which this line used to stand in for.
            is Download.State.Failed -> Text(
                text = pluralStringResource(
                    R.plurals.downloads_failed,
                    state.attempts,
                    // The stored reason is a code; the words are chosen now, in the language
                    // the reader has chosen now — `localization` 15.9.
                    DownloadFailureWords.sentence(LocalContext.current, state.reason),
                    state.attempts,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            is Download.State.Paused -> Text(
                text = stringResource(state.reason.explanationRes),
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
            )
            else -> {
                val fraction = download.fraction
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    // No size from the server, so no bar that could be honest about a
                    // fraction. `offline-downloads` would rather show an indeterminate state
                    // than a fabricated total.
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                DownloadProgressLine(download)
            }
        }

        DownloadAttemptLine(download)
    }
}

/**
 * Whether the last attempt at this download carried a transfer on or started it over.
 *
 * `offline-downloads`' *Resuming after interruption* builds both outcomes and states
 * neither on the row -- `OpdsClient.download` and `DownloadQueue` already do the resuming;
 * this is only what a reader is told about it. Drawn only once there has been an attempt to
 * say something about: a download still on its first try is neither, and saying so would be
 * the noise every other conditional line on this row avoids. iOS's `DownloadQueueSection`
 * states the same line.
 */
@Composable
private fun DownloadAttemptLine(download: Download) {
    val attempt = download.lastAttempt ?: return
    Text(
        text = stringResource(attempt.rowRes),
        style = MaterialTheme.typography.bodySmall,
        color = LocalStoryArcPalette.current.textSecondary,
    )
}

private val Download.LastAttempt.rowRes: Int
    get() = when (this) {
        Download.LastAttempt.RESUMED -> R.string.downloads_attempt_resumed
        Download.LastAttempt.RESTARTED -> R.string.downloads_attempt_restarted
    }

/**
 * How far through, and how much of what — the half of `offline-downloads` the bar alone
 * cannot carry.
 *
 * The spec asks a queued publication to have "its size shown, and progress visible on the
 * publication and in a single downloads view". The row had the bar and nothing else. What
 * there is to say is [DownloadQueueProgress]'s own; only the rendering is here, because the
 * strings are in this module. iOS's `DownloadQueueSection.progressLine` is the same line.
 */
@Composable
private fun DownloadProgressLine(download: Download) {
    val statement = DownloadQueueProgress.statement(download) ?: return
    val context = LocalContext.current
    val text = when (statement) {
        is DownloadQueueProgress.Statement.Sized -> stringResource(
            R.string.downloads_progress,
            statement.percent,
            Formatter.formatShortFileSize(context, statement.downloaded),
            Formatter.formatShortFileSize(context, statement.expected),
        )
        is DownloadQueueProgress.Statement.Unsized -> stringResource(
            R.string.downloads_progress_unsized,
            Formatter.formatShortFileSize(context, statement.downloaded),
        )
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = LocalStoryArcPalette.current.textSecondary,
    )
}

/**
 * Confirmed, because it deletes bytes — and worded for the act, because they are four acts.
 *
 * `offline-downloads` says the app "never deletes a download without asking", and although
 * that sentence is about the low-storage case, a reader's own long press deserves the same
 * courtesy.
 *
 * Which question is being asked is [DownloadQueueRemoval]'s, and its tests pin the ordering.
 * Only the words are here, because the strings are in this module.
 */
@Composable
internal fun RemoveDownloadDialog(
    download: Download,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val question = DownloadQueueRemoval.of(download)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(question.titleRes)) },
        text = { Text(removalSentence(question, download)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(question.confirmRes)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.downloads_cancel)) }
        },
    )
}

/** The promise each of the four acts makes, in the reader's words. */
@Composable
private fun removalSentence(question: DownloadQueueRemoval, download: Download): String =
    when (question) {
        // Nothing of this one is on the device yet, so neither half of the removal sentence
        // is true of it: there is no copy to delete, and there is no reading position to
        // keep in a publication nobody has opened. What is true is that the transfer stops
        // and can be started again.
        DownloadQueueRemoval.STOPPING ->
            stringResource(R.string.downloads_stop_body, download.title)
        // The same absence, without the claim that anything is being interrupted.
        DownloadQueueRemoval.DISCARDING ->
            stringResource(R.string.downloads_remove_body_unfinished, download.title)
        // `local-library` asks for more of this sentence than a download needs. Deleting an
        // imported copy "confirms, naming the title and the space to be freed, and states
        // that the original file elsewhere is untouched" — the last clause because an import
        // is the one row here with an original somewhere, and a reader must not have to
        // guess whether the app is about to reach outside itself.
        DownloadQueueRemoval.REMOVING_IMPORT -> stringResource(
            R.string.downloads_remove_body_imported,
            download.title,
            Formatter.formatShortFileSize(LocalContext.current, download.downloadedBytes),
        )
        DownloadQueueRemoval.REMOVING ->
            stringResource(R.string.downloads_remove_body, download.title)
    }

/** Why this one is not moving, in the reader's terms. */
private val Download.Pause.explanationRes: Int
    get() = when (this) {
        Download.Pause.BY_READER -> R.string.downloads_paused_by_reader
        Download.Pause.WAITING_FOR_WIFI -> R.string.downloads_paused_waiting_for_wifi
        Download.Pause.OUT_OF_SPACE -> R.string.downloads_paused_out_of_space
    }
