package app.storyarc.core.kosync

import app.storyarc.core.model.ProgressMergeOutcome
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the app and a KOReader device say to each other about a place in a book.
 *
 * Mirrors iOS's `KosyncProgressTests`, case for case.
 */
class KosyncProgressTest {

    private fun remote(progress: String, percentage: Double) =
        KosyncRemote("d", progress, percentage, "KOReader", "x")

    private fun record(position: ReadingPosition, finished: Boolean = false, synced: ReadingPosition? = null) =
        ReadingProgress(
            identity = PublicationIdentity(contentDigest = "a"),
            position = position,
            isFinished = finished,
            updatedAtEpochMillis = 1_700_000_000,
            syncedPosition = synced,
        )

    @Test
    fun `a page position goes out as a page number counted from one`() {
        assertEquals("5", KosyncProgress.progress(ReadingPosition.Page(4, 10)))
    }

    @Test
    fun `a reflowable position goes out as the document fragment of its chapter`() {
        assertEquals(
            "/body/DocFragment[3]/body",
            KosyncProgress.progress(ReadingPosition.Reflowable(0.3, "x"), fragment = 3),
        )
    }

    @Test
    fun `a listening position is not sent`() {
        assertNull(KosyncProgress.progress(ReadingPosition.Listening(0, 2, 5_000, 60_000)))
    }

    @Test
    fun `a page number from the server is a page`() {
        assertEquals(ReadingPosition.Page(6, 10), KosyncProgress.position(remote("7", 0.6), ReadingPosition.Page(0, 10)))
    }

    @Test
    fun `a page number past the end falls back to the percentage`() {
        assertEquals(ReadingPosition.Page(5, 11), KosyncProgress.position(remote("99", 0.5), ReadingPosition.Page(0, 11)))
    }

    @Test
    fun `a progress that is not a number falls back to the percentage`() {
        assertEquals(
            ReadingPosition.Page(4, 5),
            KosyncProgress.position(remote("/body/DocFragment[2]/body", 1.0), ReadingPosition.Page(0, 5)),
        )
    }

    @Test
    fun `a reflowable position takes the percentage and keeps the local locator`() {
        assertEquals(
            ReadingPosition.Reflowable(0.25, "keep"),
            KosyncProgress.position(remote("/body/DocFragment[2]/body", 0.25), ReadingPosition.Reflowable(0.9, "keep")),
        )
    }

    @Test
    fun `a percentage outside 0 to 1 is clamped`() {
        assertEquals(1.0, KosyncProgress.position(remote("x", 7.0), ReadingPosition.Reflowable(0.0, "")).fraction, 0.0)
    }

    @Test
    fun `a server ahead of an untouched device is adopted`() {
        val local = record(ReadingPosition.Page(1, 10), synced = ReadingPosition.Page(1, 10))
        val outcome = KosyncProgress.merge(remote("6", 0.5), local) as ProgressMergeOutcome.AdoptRemote
        assertEquals(ReadingPosition.Page(5, 10), outcome.progress.position)
    }

    @Test
    fun `a server behind is pushed to`() {
        val outcome = KosyncProgress.merge(remote("2", 0.1), record(ReadingPosition.Page(8, 10)))
        assertTrue(outcome is ProgressMergeOutcome.KeepLocalAndPush)
    }

    @Test
    fun `a finished local record is never undone by a partial server`() {
        val outcome = KosyncProgress.merge(remote("1", 0.1), record(ReadingPosition.Page(9, 10), finished = true))
        assertTrue((outcome as ProgressMergeOutcome.KeepLocalAndPush).progress.isFinished)
    }
}
