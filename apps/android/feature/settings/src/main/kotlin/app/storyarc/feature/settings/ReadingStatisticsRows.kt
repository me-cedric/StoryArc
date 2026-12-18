package app.storyarc.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.model.ReadingStatistics
import app.storyarc.core.persistence.ProgressStore
import app.storyarc.core.persistence.ReadingTimeStore
import java.time.ZoneId

/**
 * `reading-progress`, *Reading statistics*: time read, books finished this year and the
 * streak, as text, counted on this device. iOS's `PrivacySettings.statisticsSection` mirrors it.
 *
 * Read again when [refresh] changes, which is how a clear of the history reaches it.
 */
@Composable
internal fun ReadingStatisticsRows(refresh: Int) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current
    var statistics by remember { mutableStateOf<ReadingStatistics?>(null) }

    LaunchedEffect(refresh) {
        val finished = ProgressStore.open(context).recent(Int.MAX_VALUE)
            .filter { it.isFinished }.mapNotNull { it.finishedAtEpochMillis }
        statistics = ReadingStatistics.of(
            ReadingTimeStore.open(context).secondsByDay(), finished, System.currentTimeMillis(), ZoneId.systemDefault(),
        )
    }
    val shown = statistics ?: return

    Column(verticalArrangement = Arrangement.spacedBy(StoryArcSpace.xs)) {
        Text(
            text = stringResource(R.string.privacy_stats),
            style = MaterialTheme.typography.titleSmall,
            color = palette.textPrimary,
        )
        val minutes = shown.totalSeconds / 60
        val time = stringResource(R.string.privacy_stats_duration, minutes / 60, minutes % 60)
        listOf(
            stringResource(R.string.privacy_stats_time, time),
            stringResource(R.string.privacy_stats_finished, shown.finishedThisYear),
            stringResource(R.string.privacy_stats_streak, shown.currentStreak),
        ).forEach { Text(text = it, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary) }
        Text(
            text = stringResource(R.string.privacy_stats_note),
            style = MaterialTheme.typography.labelLarge,
            color = palette.textTertiary,
        )
    }
}
