package app.storyarc.core.audiobookshelf

import app.storyarc.core.model.ProgressMergeOutcome
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors iOS's `AudiobookshelfProgressTests`, case for case. */
class AudiobookshelfProgressTest {
    private val parts = listOf(100.0, 200.0)

    private fun record(position: ReadingPosition, finished: Boolean = false) = ReadingProgress(
        identity = PublicationIdentity(contentDigest = "a"), position = position,
        isFinished = finished, updatedAtEpochMillis = 1_700_000_000_000,
    )

    @Test
    fun `a position becomes seconds from the start of the book`() {
        assertEquals(130.0, AudiobookshelfProgress.seconds(ReadingPosition.Listening(1, 2, 30_000, 200_000), parts), 0.0)
        assertEquals(5.0, AudiobookshelfProgress.seconds(ReadingPosition.Listening(0, 2, 5_000, 100_000), parts), 0.0)
    }

    @Test
    fun `seconds become a part and an offset`() {
        assertEquals(ReadingPosition.Listening(1, 2, 30_000, 200_000), AudiobookshelfProgress.position(130.0, parts))
        assertEquals(ReadingPosition.Listening(0, 2, 99_000, 100_000), AudiobookshelfProgress.position(99.0, parts))
        assertEquals(ReadingPosition.Listening(1, 2, 0, 200_000), AudiobookshelfProgress.position(100.0, parts))
    }

    @Test
    fun `a time past the end clamps to the end of the last part, and a negative time to the start`() {
        assertEquals(ReadingPosition.Listening(1, 2, 200_000, 200_000), AudiobookshelfProgress.position(9_999.0, parts))
        assertEquals(ReadingPosition.Listening(0, 2, 0, 100_000), AudiobookshelfProgress.position(-5.0, parts))
    }

    @Test
    fun `a remote that is ahead is adopted, and one that is behind keeps local`() {
        val local = record(ReadingPosition.Listening(0, 2, 50_000, 100_000))

        val ahead = AudiobookshelfProgress.merge(AbsProgress(150.0), local, parts)
        assertTrue(ahead is ProgressMergeOutcome.AdoptRemote)
        assertEquals(ReadingPosition.Listening(1, 2, 50_000, 200_000), (ahead as ProgressMergeOutcome.AdoptRemote).progress.position)

        assertTrue(AudiobookshelfProgress.merge(AbsProgress(10.0), local, parts) is ProgressMergeOutcome.KeepLocalAndPush)
    }

    @Test
    fun `finished is sticky in both directions`() {
        val local = record(ReadingPosition.Listening(0, 2, 5_000, 100_000))
        val finished = AudiobookshelfProgress.merge(AbsProgress(1.0, isFinished = true, lastUpdate = 7), local, parts)
        assertTrue(finished is ProgressMergeOutcome.AdoptRemote)
        assertEquals(7L, (finished as ProgressMergeOutcome.AdoptRemote).progress.finishedAtEpochMillis)

        val done = record(ReadingPosition.Listening(1, 2, 200_000, 200_000), finished = true)
        assertTrue(AudiobookshelfProgress.merge(AbsProgress(5.0), done, parts) is ProgressMergeOutcome.KeepLocalAndPush)
    }
}
