package app.storyarc.feature.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette

/**
 * What the app is doing, and what a reader can do about it. The app shell provides it; any
 * screen's top bar draws [ActivityAction] and needs no parameter for it.
 */
class ActivityHost(
    val jobs: List<ActivityJob>,
    val onRetry: (ActivityJob) -> Unit = {},
    val onDismiss: (ActivityJob) -> Unit = {},
    /** Where a screen reports work of its own, such as a comic fetched to be opened. */
    val ledger: ActivityJobs? = null,
)

val LocalActivity = staticCompositionLocalOf<ActivityHost?> { null }

@Composable
private fun progressWords(progress: ActivityProgress): String? = when (progress) {
    ActivityProgress.Indeterminate -> null
    is ActivityProgress.Fraction -> stringResource(R.string.activity_percent, progress.percent)
    is ActivityProgress.Count -> stringResource(R.string.activity_count, progress.done, progress.total)
}

/**
 * A top-bar action: a small progress ring while something runs, a clock while it waits, a
 * warning when it failed. A tap opens the list. It draws nothing while no job exists, and it is
 * one control with a text alternative that names the lead job, read aloud when it changes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityAction(modifier: Modifier = Modifier) {
    val host = LocalActivity.current ?: return
    val line = ActivityJobs.line(host.jobs) ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    val lead = listOfNotNull(line.job.title, line.job.step).joinToString(" — ")
    val description = if (line.more > 0) {
        stringResource(R.string.activity_action_more, lead, line.more)
    } else {
        stringResource(R.string.activity_action, lead)
    }
    IconButton(
        onClick = { open = true },
        modifier = modifier.testTag("activity-action").semantics {
            contentDescription = description
            liveRegion = LiveRegionMode.Polite
        },
    ) {
        when (line.job.state) {
            ActivityState.Failed -> Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            ActivityState.Waiting -> Icon(Icons.Filled.Schedule, contentDescription = null)
            else -> {
                val percent = line.job.progress.percent
                if (percent == null) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                } else {
                    CircularProgressIndicator(progress = { percent / 100f }, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }
        }
    }
    if (open) {
        ModalBottomSheet(
            onDismissRequest = {
                open = false
                // A reader who has seen a failure has had it said. It stays only until then.
                host.jobs.filter { it.state == ActivityState.Failed }.forEach(host.onDismiss)
            },
        ) {
            ActivityList(host)
        }
    }
}

@Composable
internal fun ActivityList(host: ActivityHost) {
    Column(Modifier.padding(bottom = 24.dp)) {
        Text(
            text = stringResource(R.string.activity_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        host.jobs.sortedBy { it.kind.ordinal }.forEach { job -> ActivityRow(job, host.onRetry) }
    }
}

@Composable
private fun ActivityRow(job: ActivityJob, onRetry: (ActivityJob) -> Unit) {
    val words = progressWords(job.progress)
    val state = when (job.state) {
        ActivityState.Failed -> stringResource(R.string.activity_failed)
        ActivityState.Waiting -> stringResource(R.string.activity_waiting)
        else -> null
    }
    ListItem(
        supportingContent = {
            Column {
                val line = listOfNotNull(state, job.step, words).joinToString(" · ")
                if (line.isNotEmpty()) Text(line)
                val percent = job.progress.percent
                if (job.state == ActivityState.Running && percent != null) {
                    LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            }
        },
        trailingContent = if (job.state == ActivityState.Failed) {
            {
                TextButton(
                    onClick = { onRetry(job) },
                    // Text, so `accentText` and not `primary`, which is 3.7:1 on the dark surface.
                    colors = ButtonDefaults.textButtonColors(contentColor = LocalStoryArcPalette.current.accentText),
                ) { Text(stringResource(R.string.activity_try_again)) }
            }
        } else {
            null
        },
        content = { Text(job.title) },
    )
}
