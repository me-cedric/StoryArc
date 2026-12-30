package app.storyarc.feature.library

import app.storyarc.core.model.Download
import app.storyarc.core.model.LibraryDocumentFailure
import app.storyarc.core.persistence.SyncStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `background-activity`: the existing runners report into the one model through thin adapters. */
class ActivityAdaptersTest {
    private fun download(id: String, state: Download.State, bytes: Long = 0, expected: Long? = null) = Download(
        id = id, title = id, remote = "r", mediaType = "application/zip",
        state = state, expectedBytes = expected, downloadedBytes = bytes,
    )

    private fun downloads(list: List<Download>) =
        ActivityAdapters.downloads(list, title = "Downloads") { "$it left" }

    @Test
    fun `no active download gives no job`() {
        assertNull(downloads(emptyList()))
        assertNull(downloads(listOf(download("a", Download.State.Finished))))
    }

    @Test
    fun `queued and running downloads are one running job with the count left`() {
        val job = downloads(listOf(download("a", Download.State.Running), download("b", Download.State.Queued)))!!
        assertEquals(ActivityKind.Downloads, job.kind)
        assertEquals(ActivityState.Running, job.state)
        assertEquals("2 left", job.step)
        assertEquals(ActivityProgress.Indeterminate, job.progress)
    }

    @Test
    fun `a fraction shows when every active download states its size`() {
        val job = downloads(
            listOf(
                download("a", Download.State.Running, bytes = 25, expected = 100),
                download("b", Download.State.Queued, bytes = 0, expected = 100),
            ),
        )!!
        assertEquals(ActivityProgress.Fraction(0.125f), job.progress)
    }

    @Test
    fun `downloads the reader or the network paused are waiting, and failed ones are failed`() {
        val paused = download("a", Download.State.Paused(Download.Pause.BY_READER))
        assertEquals(ActivityState.Waiting, downloads(listOf(paused))!!.state)
        val failed = download("b", Download.State.Failed("No answer", 3))
        assertEquals(ActivityState.Failed, downloads(listOf(failed))!!.state)
        assertEquals(ActivityState.Running, downloads(listOf(failed, download("c", Download.State.Running)))!!.state)
    }

    private fun sync(status: SyncStatus) = ActivityAdapters.sync(status, "Library sync", "Syncing", "No answer", "Cannot read")

    @Test
    fun `a sync that runs is running and an unreachable place is waiting`() {
        assertEquals(ActivityState.Running, sync(SyncStatus.Syncing)!!.state)
        assertEquals("Syncing", sync(SyncStatus.Syncing)!!.step)
        assertEquals(ActivityState.Waiting, sync(SyncStatus.Unreachable)!!.state)
        assertEquals("No answer", sync(SyncStatus.Unreachable)!!.step)
    }

    @Test
    fun `a sync with nothing to say gives no job`() {
        assertNull(sync(SyncStatus.Off))
        assertNull(sync(SyncStatus.Idle))
        assertNull(sync(SyncStatus.Synced(1L)))
    }

    @Test
    fun `a refused place is a failure`() {
        val job = sync(SyncStatus.Refused(LibraryDocumentFailure.NotALibraryDocument))!!
        assertEquals(ActivityState.Failed, job.state)
    }

    @Test
    fun `held positions are one waiting job with the count, and none is no job`() {
        assertNull(ActivityAdapters.pendingPositions(0, "Reading positions") { "$it waiting" })
        val job = ActivityAdapters.pendingPositions(3, "Reading positions") { "$it waiting" }!!
        assertEquals(ActivityKind.PendingPositions, job.kind)
        assertEquals(ActivityState.Waiting, job.state)
        assertEquals("3 waiting", job.step)
    }
}
