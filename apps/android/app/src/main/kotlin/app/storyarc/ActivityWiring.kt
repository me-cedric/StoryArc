package app.storyarc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.storyarc.feature.library.ActivityAdapters
import app.storyarc.feature.library.ActivityHost
import app.storyarc.core.persistence.KavitaProgressStore
import app.storyarc.feature.library.ActivityJobs
import app.storyarc.feature.library.retryActivity
import app.storyarc.feature.library.R as LibraryR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Every job the app is running, joined for the indicator on the main pages
 * (`background-activity`). The runners keep their own state; this reads it through the adapters,
 * and the library's ledger adds what the library itself reports (a source read, a comic being
 * opened).
 */
private const val HELD_POSITIONS_POLL_MS = 5_000L

@Composable
internal fun activityHost(host: AppHost): ActivityHost {
    val sync = LibrarySyncHub.runner(host.activity).status.collectAsStateWithLifecycle().value
    val reported = host.library.activity.jobs.collectAsStateWithLifecycle().value
    val downloads = host.downloads.value.downloads
    val downloadsTitle = stringResource(LibraryR.string.activity_downloads)
    val syncTitle = stringResource(LibraryR.string.activity_sync)
    val syncing = stringResource(LibraryR.string.activity_syncing)
    val unreachable = stringResource(LibraryR.string.activity_sync_unreachable)
    val refused = stringResource(LibraryR.string.activity_sync_refused)
    val leftWords = LibraryR.string.activity_downloads_left
    val context = host.activity
    val positionsTitle = stringResource(LibraryR.string.activity_positions)
    val positionsWaiting = LibraryR.string.activity_positions_waiting
    // Positions held for a server that was not there; read now and then, since nothing flows.
    val held = produceState(0, context) {
        while (true) {
            value = withContext(Dispatchers.IO) { KavitaProgressStore.open(context).heldPositions() }
            delay(HELD_POSITIONS_POLL_MS)
        }
    }.value
    val jobs = remember(sync, reported, downloads, downloadsTitle, syncTitle, held) {
        listOfNotNull(
            ActivityAdapters.sync(sync, syncTitle, syncing, unreachable, refused),
            ActivityAdapters.downloads(downloads, downloadsTitle) { context.getString(leftWords, it) },
            ActivityAdapters.pendingPositions(held, positionsTitle) { context.getString(positionsWaiting, it) },
        ) + reported
    }
    return remember(jobs) { ActivityHost(jobs, onRetry = { host.library.retryActivity(it) }, onDismiss = { host.library.activity.dismiss(it.id) }, ledger = host.library.activity) }
}
