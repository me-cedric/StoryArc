package app.storyarc.feature.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `background-activity`, no double-up: while the Library strip already says a source is being
 * read, the indicator on that screen omits the source-read row. Both states are asserted, so
 * a filter that always drops, or never drops, fails by name.
 */
class ActivityStripOverlapTest {
    private fun job(id: String, kind: ActivityKind, state: ActivityState = ActivityState.Running) =
        ActivityJob(id, kind, id, null, ActivityProgress.Indeterminate, state)

    private val host = ActivityHost(
        listOf(
            job("source-read-1", ActivityKind.SourceRead),
            job("source-read-2", ActivityKind.SourceRead, ActivityState.Failed),
            job("downloads", ActivityKind.Downloads),
        ),
    )

    @Test
    fun theStripSpeakingOfTheReadDropsTheRunningSourceReadRow() {
        for (notice in listOf(LibraryNotice.StillBeingRead(1), LibraryNotice.Cached(1L), LibraryNotice.Refreshing)) {
            val ids = ActivityOverlap.without(host, notice).jobs.map { it.id }
            assertEquals("$notice leaves a failure and the download", listOf("source-read-2", "downloads"), ids)
        }
    }

    @Test
    fun aStripWithNothingToSayAboutTheReadKeepsEveryRow() {
        for (notice in listOf(LibraryNotice.Nothing, LibraryNotice.Checked(1L), LibraryNotice.Scanning(3))) {
            assertEquals("$notice keeps all rows", host.jobs, ActivityOverlap.without(host, notice).jobs)
        }
    }

    @Test
    fun aFailedReadIsNeverStrippedBecauseTheStripDoesNotSayItFailed() {
        val kept = ActivityOverlap.without(host, LibraryNotice.Refreshing).jobs
        assertTrue(kept.any { it.id == "source-read-2" && it.state == ActivityState.Failed })
    }
}
