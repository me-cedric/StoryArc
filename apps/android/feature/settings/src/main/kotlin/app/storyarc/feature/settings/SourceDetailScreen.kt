package app.storyarc.feature.settings

import android.content.Context
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import app.storyarc.core.designsystem.control.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceAction
import app.storyarc.core.model.SourceDiagnosis
import app.storyarc.core.model.reachesOnlyAnotherDevice
import app.storyarc.core.model.SourceFailure
import app.storyarc.core.model.SourceRemovalWording
import app.storyarc.core.persistence.ImportedCopies
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One source, in full, and the five things that can be done to it.
 *
 * `sources`: opening a source's detail screen shows "the state, the last successful sync, the
 * last error in plain language, the item count, and the bytes downloaded", and offers
 * "actions to test the connection, refresh, clear the cache, remove downloads, and remove the
 * source". The settings list carried two of the fields and one of the actions; the audit
 * called the gap out, and this is the screen the scenario describes.
 *
 * Which actions this particular source is offered is [SourceDiagnosis]'s answer, not this
 * screen's — a decision with three inputs and no pixels belongs where a test can reach it.
 * iOS's `SourceDetail` draws the same rows in the same order.
 */
@Composable
internal fun SourceDetailScreen(
    source: Source,
    diagnosis: SourceDiagnosis,
    onAction: (SourceAction) -> Unit,
    onBack: () -> Unit,
    onBrowse: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current
    // Read through `LocalConfiguration`, which recomposes when the configuration changes:
    // `settings-and-about` lets a reader override the language in place, and a date read
    // off `Locale.getDefault()` -- what `DateUtils.formatDateTime` uses for day and month
    // names -- would still be in the old one.
    val locale = LocalConfiguration.current.locales[0]
    val is24Hour = DateFormat.is24HourFormat(context)
    var confirming by remember { mutableStateOf<SourceAction?>(null) }

    confirming?.let { action ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(stringResource(confirmTitle(action), source.displayName)) },
            // Stated before it is asked, per `sources`: a reader must not have to guess
            // whether this deletes their comics.
            text = {
                if (action == SourceAction.REMOVE_DOWNLOADS) {
                    Text(
                        stringResource(
                            R.string.sources_remove_downloads_body,
                            Formatter.formatFileSize(context, diagnosis.downloadedBytes),
                        ),
                    )
                } else {
                    // Which sentence, and with what figures, is [SourceRemovalWording]'s answer
                    // from the same diagnosis the *Downloaded* field was drawn from. The body
                    // used to say that no files are deleted whatever the source held — false
                    // for any source with a download, since `SettingsHost` deletes them first
                    // — and `SourcesGroup`'s delete button asks the same rule the same way.
                    Text(removalBody(SourceRemovalWording.of(diagnosis)))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = null
                    onAction(action)
                    // The screen goes with the source. A detail screen for a source that is
                    // no longer in the registry is a page describing nothing, and its
                    // remaining buttons would act on an id the app has already forgotten.
                    if (action == SourceAction.REMOVE) onBack()
                }) {
                    Text(
                        text = stringResource(label(action)),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = null }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(source.displayName) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(StoryArcSpace.gutter),
            verticalArrangement = Arrangement.spacedBy(StoryArcSpace.md),
        ) {
            Field(
                label = stringResource(R.string.sources_detail_status),
                value = stringResource(if (source.reachesOnlyAnotherDevice) R.string.sources_state_not_tried else status(diagnosis.state)),
            )
            Field(
                label = stringResource(R.string.sources_detail_last_sync),
                value = diagnosis.lastSuccessfulSyncEpochMillis?.let { moment(locale, it, is24Hour) }
                    ?: stringResource(R.string.sources_detail_never),
            )
            diagnosis.failure?.let { failure ->
                Field(
                    label = stringResource(R.string.sources_detail_last_error),
                    // The last error, in the reader's words rather than the network's. An
                    // unreachable source names when it stopped answering; a refused
                    // credential carries its own sentence, written where the refusal
                    // happened.
                    value = when (failure) {
                        is SourceFailure.Unreachable -> stringResource(
                            R.string.sources_detail_error_unreachable,
                            moment(locale, failure.sinceEpochMillis, is24Hour),
                        )
                        is SourceFailure.Unauthorized -> failure.reason
                    },
                )
            }
            Field(
                label = stringResource(R.string.sources_detail_items),
                // *At least*, where the read stopped at its own limit and no total is known
                // yet. `library-browsing` asks that "the number shown is never presented as
                // the whole", and every source is read in a bounded first helping — so a
                // reader whose server holds five thousand titles was shown "137 titles" with
                // no way to tell that from a server that holds 137. Once a continuation
                // learns the server's own total, the field states the progress instead —
                // `sources`' *More from a source than the library holds*.
                value = itemsText(diagnosis),
            )
            Field(
                label = stringResource(R.string.sources_detail_downloaded),
                value = Formatter.formatFileSize(context, diagnosis.downloadedBytes),
            )

            // `reading-progress`' *Source cannot store progress*: a source with no progress
            // mechanism keeps positions locally only, "and the source detail screen states
            // that progress for it does not sync". Under the fields rather than beside them,
            // because it is a fact about the source rather than a value that changes — and it
            // belongs on this screen rather than in the list, which describes what a kind of
            // source *is* before one exists.
            //
            // The identifier clause is the one a `kind` alone gets wrong. "On this device" is
            // a real registered source of kind `LOCAL_FOLDER` — `ImportedCopies` puts it in
            // the registry the moment a reader imports a file — so the kind says it cannot
            // hold a position, and the sentence written for a folder on a NAS then tells a
            // reader that the device cannot store progress and that their place is kept on
            // the device. A category error and a tautology in one line. `SourcesGroup` and
            // `SettingsScreen` exclude the same identifier from removal for the same reason:
            // it is not a source the reader added, it is where the app keeps their own copies.
            if (source.id != ImportedCopies.SOURCE_ID && !source.kind.syncsReadingProgress) {
                Text(
                    text = stringResource(R.string.sources_detail_progress_local_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }

            // `network-share`' *Encrypted transport*: "the source detail screen states whether
            // the connection is encrypted". The sentence lived only in the add-share sheet,
            // which a reader sees once, before the source exists.
            //
            // [transportNote] chooses it, from what the last session with this share
            // negotiated. This block used to draw one fixed string, so the screen stated a
            // fact about a reader's security that no code had measured.
            transportNote(source.kind, diagnosis.transport, source.locator)?.let { note ->
                Text(
                    text = note.dialect?.let { stringResource(note.text, it) }
                        ?: stringResource(note.text),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }

            // One grouped list, as iOS draws it: the actions that are safe to repeat in a card,
            // and Remove alone in a card of its own, last, in the destructive style.
            // `sources`, *A source's actions are one grouped list*.
            val rows = buildList {
                if (source.kind.hasItsOwnBrowser) {
                    add(ActionRow(stringResource(R.string.sources_action_browse), "browse-row", onBrowse))
                }
                diagnosis.actions.filter { it != SourceAction.REMOVE }.forEach { action ->
                    add(
                        ActionRow(stringResource(label(action)), null, onClick = {
                            // The one that deletes bytes asks first; the others are cheap and
                            // undoable by doing them again, and a confirmation on "Refresh" is a
                            // dialog between a reader and the thing they already asked for.
                            if (action.isDestructive) confirming = action else onAction(action)
                        }),
                    )
                }
            }
            if (rows.isNotEmpty()) ActionGroup(rows, "source-actions")
            if (SourceAction.REMOVE in diagnosis.actions) {
                ActionGroup(
                    listOf(
                        ActionRow(
                            label = stringResource(label(SourceAction.REMOVE)),
                            tag = null,
                            destructive = true,
                            onClick = { confirming = SourceAction.REMOVE },
                        ),
                    ),
                    "source-remove",
                )
            }

            // The two standing facts about removal — the downloads go, the reading positions
            // stay thirty days — under the actions, read *before* the tap, which is when they
            // are useful. Not a sentence in the confirmation: iOS's dialog at the largest text
            // size holds about seven short lines and does not scroll, and lost the thirty days
            // that way on 2026-09-05; this dialog scrolls, and mirrors the placement anyway so
            // that a reader is told the same thing at the same moment on both platforms. The
            // dialog keeps the one sentence with this source's figures in it. Shown whenever
            // removal is offered, so it is never a surprise in the dialog that follows.
            if (SourceAction.REMOVE in diagnosis.actions) {
                Text(
                    text = stringResource(R.string.sources_remove_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }
        }
    }
}

/** One tappable row of an [ActionGroup]. */
private class ActionRow(
    val label: String,
    val tag: String?,
    val onClick: () -> Unit,
    val destructive: Boolean = false,
)

/**
 * Rows in one card, separated by hairlines, each at least 48 dp tall with the whole row as its
 * tap target. Material 3's list pattern, in place of centred text buttons that all looked alike.
 */
@Composable
private fun ActionGroup(rows: List<ActionRow>, tag: String) {
    val palette = LocalStoryArcPalette.current
    Card(modifier = Modifier.fillMaxWidth().testTag(tag)) {
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider()
            ListItem(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .let { if (row.tag != null) it.testTag(row.tag) else it }
                    .clickable(role = Role.Button, onClick = row.onClick),
            ) {
                Text(
                    text = row.label,
                    color = if (row.destructive) MaterialTheme.colorScheme.error else palette.textPrimary,
                )
            }
        }
    }
}

/**
 * What the item row says: the exact count once a read finished, "at least" while it has not
 * learned a total, or "N of M" while it has.
 *
 * `sources`' *More from a source than the library holds*: "the source detail states the
 * progress ... while it reads, and 'holds more' disappears when the read completes" -- the
 * same three states [diagnosis] already carries, read in the order that makes each one true
 * only when the last one is not.
 */
@Composable
private fun itemsText(diagnosis: SourceDiagnosis): String {
    if (!diagnosis.isPartial) {
        return pluralStringResource(R.plurals.sources_detail, diagnosis.itemCount, diagnosis.itemCount)
    }
    val read = diagnosis.readCount
    val total = diagnosis.readTotal
    if (read != null && total != null) {
        return pluralStringResource(R.plurals.sources_detail_progress, total, read, total)
    }
    return pluralStringResource(R.plurals.sources_detail_partial, diagnosis.itemCount, diagnosis.itemCount)
}

/**
 * A label and its value, on one row.
 *
 * `settings-and-about` puts a setting's current value beside its name so it can be read
 * without entering anything, and a diagnosis is five of exactly that.
 */
@Composable
private fun Field(label: String, value: String) {
    val palette = LocalStoryArcPalette.current
    // A flow, so a value too long to share the line goes under its label. In a row the value
    // measured first and left the label one letter wide at font scale 2.0.
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            // One row, announced once rather than as two unrelated pieces of text on the
            // way past.
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textPrimary,
            modifier = Modifier.padding(end = StoryArcSpace.md),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = palette.textSecondary,
        )
    }
}

/**
 * A moment, as the reader's own locale writes one.
 *
 * The platform's formatter rather than a pattern of this app's own: a date is one of the
 * few things every device already knows how to write, and `localization` asks for dates
 * "in the reader's locale" rather than in ours.
 *
 * A skeleton, not `DateUtils.formatDateTime`: measured, `DateUtils` moves the clock between
 * 12- and 24-hour with the context it is given, but still writes the month name from
 * `Locale.getDefault()` -- a French reader saw "Oct 1, 2026, 17:06", the hour right and the
 * month wrong. `getBestDateTimePattern` takes the locale for the words and the order, and
 * [is24Hour] keeps the device's own clock setting, which a locale alone does not carry.
 */
internal fun moment(locale: Locale, epochMillis: Long, is24Hour: Boolean): String {
    val pattern = DateFormat.getBestDateTimePattern(locale, if (is24Hour) "yMMMdHm" else "yMMMdhm")
    return SimpleDateFormat(pattern, locale).format(Date(epochMillis))
}

private fun label(action: SourceAction): Int = when (action) {
    SourceAction.RECONNECT -> R.string.sources_action_reconnect
    SourceAction.TEST_CONNECTION -> R.string.sources_action_test
    SourceAction.REFRESH -> R.string.sources_action_refresh
    SourceAction.CLEAR_CACHE -> R.string.sources_action_clear_cache
    SourceAction.REMOVE_DOWNLOADS -> R.string.sources_action_remove_downloads
    SourceAction.REMOVE -> R.string.sources_remove
}

private fun confirmTitle(action: SourceAction): Int =
    if (action == SourceAction.REMOVE_DOWNLOADS) {
        R.string.sources_remove_downloads_title
    } else {
        R.string.sources_remove_title
    }
