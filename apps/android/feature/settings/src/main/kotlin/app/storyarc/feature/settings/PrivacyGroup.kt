package app.storyarc.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import app.storyarc.core.designsystem.control.OutlinedButton
import androidx.compose.material3.Text
import app.storyarc.core.designsystem.control.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.model.AppSettings
import app.storyarc.core.model.SourceKind
import app.storyarc.core.persistence.ProgressStore
import app.storyarc.core.persistence.SourceStore
import app.storyarc.core.persistence.StorageUsage
import kotlinx.coroutines.launch

/**
 * The privacy posture, stated rather than toggled, and the three things a reader can clear.
 *
 * `settings-and-about` asks for the posture to be "verifiable rather than merely stated",
 * and the reason there is nothing to *switch* here is the point: the app has no account, no
 * backend and no analytics, so there is nothing to opt out of. A screen full of disabled
 * toggles would imply the opposite.
 *
 * What it does have is data to give back, "individually clearable, each stating what it
 * removes and how much space it frees". The size is the point — "clear cache" with no number
 * behind it asks a reader to guess whether it is worth doing.
 *
 * Downloads used to be named as absent rather than shown as zero. They are a real row now,
 * with a real size, because `offline-downloads` landed and the sentence saying nothing
 * downloads yet had stopped being true.
 */
@Composable
internal fun PrivacyGroup(
    /** What the reader has chosen, because this screen now holds a switch as well. */
    settings: AppSettings,
    /** How the switch below records a change, the way every other settings group does. */
    onChange: (AppSettings) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * What the downloads weigh, asked of the filesystem by the caller — the same number the
     * Downloads group states, for the same reason: the system can reclaim a download, and a
     * total that counts bytes nobody has makes a reader distrust the screen.
     */
    downloadedBytes: Long = 0L,
    /**
     * Removes every download. `settings-and-about` asks for cache, reading history *and*
     * downloads to be "individually clearable", and the third one used to be a sentence
     * saying nothing downloads yet. Something does now.
     */
    onClearDownloads: () -> Unit = {},
    /** The row a search result pointed at, if the reader arrived through one. */
    highlight: SettingsAnchor? = null,
) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val usage = remember { StorageUsage(context) }

    // Measured once on entry and again after a clear, rather than on every frame: walking a
    // directory tree is not a thing to do while a list scrolls.
    var cacheBytes by remember { mutableLongStateOf(usage.cacheBytes()) }
    var historyBytes by remember { mutableLongStateOf(usage.historyBytes()) }
    // Seeded from the caller and dropped to zero on a clear, because the caller measured
    // before this screen opened and the row has to go to zero under the reader's finger
    // rather than on the next visit.
    var downloadBytes by remember { mutableLongStateOf(downloadedBytes) }
    var confirmingHistory by remember { mutableStateOf(false) }
    var confirmingDownloads by remember { mutableStateOf(false) }
    // Bumped by a clear of the history, so the statistics read the store again.
    var cleared by remember { mutableIntStateOf(0) }
    val hasSynchronizingSource = remember {
        SourceStore.open(context).registry().sources.any { it.kind == SourceKind.KAVITA_SERVER || it.kind == SourceKind.KOMGA_SERVER }
    }

    if (confirmingHistory) {
        AlertDialog(
            onDismissRequest = { confirmingHistory = false },
            title = { Text(stringResource(R.string.privacy_clear_history)) },
            text = {
                Column {
                    clearHistoryMessageResIds(hasSynchronizingSource).forEach {
                        Text(stringResource(it))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmingHistory = false
                    scope.launch {
                        ProgressStore.open(context).clear()
                        historyBytes = usage.historyBytes()
                        cleared++
                    }
                }) {
                    Text(
                        text = stringResource(R.string.privacy_clear),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingHistory = false }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }

    // Confirmed, unlike the cache: these are files a reader chose to fetch, and some of
    // them came over a connection they pay for. The body names what survives, for the same
    // reason the reset dialogue does.
    if (confirmingDownloads) {
        AlertDialog(
            onDismissRequest = { confirmingDownloads = false },
            title = { Text(stringResource(R.string.privacy_clear_downloads)) },
            text = { Text(stringResource(R.string.privacy_clear_downloads_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDownloads = false
                    onClearDownloads()
                    downloadBytes = 0L
                }) {
                    Text(
                        text = stringResource(R.string.privacy_clear),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDownloads = false }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(StoryArcSpace.md)) {
        Text(
            text = stringResource(R.string.privacy_statement),
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textPrimary,
        )
        Text(
            text = stringResource(R.string.privacy_sources),
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textSecondary,
        )

        ReadingStatisticsRows(refresh = cleared)

        ClearableRow(
            titleRes = R.string.privacy_cache,
            noteRes = R.string.privacy_cache_note,
            clearLabelRes = R.string.privacy_clear_cache,
            bytes = cacheBytes,
            modifier = Modifier.settingsHighlight(SettingsAnchor.CLEAR_CACHE, highlight),
            // No confirmation: a cache is by definition rebuildable, and asking twice for
            // something with no consequence teaches a reader to click through dialogues.
            onClear = {
                usage.clearCache()
                cacheBytes = usage.cacheBytes()
            },
        )

        ClearableRow(
            titleRes = R.string.privacy_history,
            noteRes = R.string.privacy_history_note,
            clearLabelRes = R.string.privacy_clear_history,
            bytes = historyBytes,
            modifier = Modifier.settingsHighlight(SettingsAnchor.CLEAR_HISTORY, highlight),
            onClear = { confirmingHistory = true },
        )

        ClearableRow(
            titleRes = R.string.privacy_downloads,
            noteRes = R.string.privacy_downloads_note,
            clearLabelRes = R.string.privacy_clear_downloads,
            bytes = downloadBytes,
            modifier = Modifier.settingsHighlight(SettingsAnchor.CLEAR_DOWNLOADS, highlight),
            size = android.text.format.Formatter.formatShortFileSize(context, downloadBytes),
            onClear = { confirmingDownloads = true },
        )

        CoverLookupRow(settings = settings, onChange = onChange, highlight = highlight)

        DiagnosticRow(highlight = highlight)
    }
}

/**
 * The diagnostic export, shown before it can be shared.
 *
 * Inline rather than on its own screen. `settings-and-about` requires the reader to see
 * the text before sharing it, and a screen they have to navigate to and back from puts
 * distance between reading it and deciding — which is the one moment that matters here.
 */
@Composable
private fun DiagnosticRow(highlight: SettingsAnchor?) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current
    var text by remember { mutableStateOf<String?>(null) }

    Column(
        verticalArrangement = Arrangement.spacedBy(StoryArcSpace.sm),
        modifier = Modifier.settingsHighlight(SettingsAnchor.DIAGNOSTIC, highlight),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.privacy_diagnostic),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary,
                )
                Text(
                    text = stringResource(R.string.privacy_diagnostic_note),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textTertiary,
                )
            }
            OutlinedButton(
                // Built on show rather than on composition. It reads five stores, and a
                // Privacy screen should not do that to draw a row nobody expanded.
                onClick = {
                    text = if (text == null) {
                        // The registry is read here rather than held, the way the byte totals
                        // are: the report states what is configured at the moment the reader
                        // asks for it, and only the count survives into the text.
                        Diagnostic.text(context, SourceStore.open(context).registry())
                    } else {
                        null
                    }
                },
            ) {
                Text(
                    stringResource(
                        if (text == null) R.string.privacy_diagnostic_show else R.string.privacy_diagnostic_hide,
                    ),
                )
            }
        }

        text?.let { report ->
            Text(
                text = report,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = palette.textSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceSunken, RoundedCornerShape(StoryArcSpace.sm))
                    .padding(StoryArcSpace.sm),
            )
            // Share only. The system sheet already offers "Copy", and a second button
            // beside it would be StoryArc reimplementing a platform affordance.
            OutlinedButton(onClick = { context.startActivity(Diagnostic.shareIntent(report)) }) {
                Text(stringResource(R.string.privacy_diagnostic_share))
            }
        }
    }
}

@Composable
private fun ClearableRow(
    titleRes: Int,
    noteRes: Int,
    /** What a screen reader calls the button. Two visible "Clear"s cannot be told apart by ear. */
    clearLabelRes: Int,
    bytes: Long,
    modifier: Modifier = Modifier,
    /**
     * How the size reads.
     *
     * A parameter rather than always this default, because the downloads row passes the
     * same [android.text.format.Formatter.formatShortFileSize] call explicitly — one number
     * rendered two ways in one screen reads as two numbers, and the cache and the history
     * appear only here, so they take the default.
     */
    size: String = android.text.format.Formatter.formatShortFileSize(LocalContext.current, bytes),
    onClear: () -> Unit,
) {
    val palette = LocalStoryArcPalette.current
    val clearLabel = stringResource(clearLabelRes)

    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            // A clear rewrites this size in place; without a live region TalkBack says nothing
            // and the reader cannot tell that the clear worked.
            Text(
                text = stringResource(titleRes, size),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textPrimary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Text(
                text = stringResource(noteRes),
                style = MaterialTheme.typography.labelLarge,
                color = palette.textTertiary,
            )
        }
        OutlinedButton(
            onClick = onClear,
            enabled = bytes > 0,
            modifier = Modifier.semantics { contentDescription = clearLabel },
        ) {
            Text(stringResource(R.string.privacy_clear))
        }
    }
}

/**
 * The message strings the clear-history confirmation shows, in order.
 *
 * Lifted out of the composable so a test can reach the decision without a host to render
 * an alert dialog in. iOS mirrors this in `PrivacySettings.clearHistoryMessageKeys`.
 */
internal fun clearHistoryMessageResIds(hasSynchronizingSource: Boolean): List<Int> =
    if (hasSynchronizingSource) {
        listOf(R.string.privacy_clear_history_body, R.string.privacy_clear_history_server_note)
    } else {
        listOf(R.string.privacy_clear_history_body)
    }
