package app.storyarc.feature.library

import app.storyarc.core.model.Download
import app.storyarc.core.persistence.SyncStatus

/**
 * Thin adapters from the runners that already exist to [ActivityJob] values. A runner keeps its
 * own logic and its own state; these only read it. Words come in as arguments because a job is
 * shown in the reader's language.
 */
object ActivityAdapters {
    const val DOWNLOADS = "downloads"
    const val LIBRARY_SYNC = "library-sync"
    const val PENDING_POSITIONS = "pending-positions"

    /**
     * Reading positions held for a server that was not there. They reach it when it comes back,
     * so the job is a grey waiting row; none held is no job.
     */
    fun pendingPositions(held: Int, title: String, waiting: (Int) -> String): ActivityJob? =
        if (held <= 0) null else ActivityJob(
            PENDING_POSITIONS, ActivityKind.PendingPositions, title, waiting(held),
            ActivityProgress.Indeterminate, ActivityState.Waiting,
        )

    /** The download queue as one job, or null when nothing is queued, paused or failed. */
    fun downloads(downloads: List<Download>, title: String, left: (Int) -> String): ActivityJob? {
        val active = downloads.filter { it.state.isActive }
        val paused = downloads.filter { it.state is Download.State.Paused }
        val failed = downloads.filter { it.state is Download.State.Failed }
        val state = when {
            active.isNotEmpty() -> ActivityState.Running
            paused.isNotEmpty() -> ActivityState.Waiting
            failed.isNotEmpty() -> ActivityState.Failed
            else -> return null
        }
        val shown = active.ifEmpty { paused.ifEmpty { failed } }
        val sized = shown.mapNotNull { it.expectedBytes?.takeIf { bytes -> bytes > 0 } }
        val progress = if (state == ActivityState.Running && sized.size == shown.size) {
            ActivityProgress.Fraction(shown.sumOf { it.downloadedBytes }.toFloat() / sized.sum())
        } else {
            ActivityProgress.Indeterminate
        }
        return ActivityJob(DOWNLOADS, ActivityKind.Downloads, title, left(shown.size), progress, state)
    }

    /** The library sync as one job. A sync with nothing to say (off, idle, done) is no job. */
    fun sync(status: SyncStatus, title: String, syncing: String, unreachable: String, refused: String): ActivityJob? {
        val (state, step) = when (status) {
            SyncStatus.Syncing -> ActivityState.Running to syncing
            SyncStatus.Unreachable -> ActivityState.Waiting to unreachable
            is SyncStatus.Refused -> ActivityState.Failed to refused
            else -> return null
        }
        return ActivityJob(LIBRARY_SYNC, ActivityKind.LibrarySync, title, step, ActivityProgress.Indeterminate, state)
    }
}
