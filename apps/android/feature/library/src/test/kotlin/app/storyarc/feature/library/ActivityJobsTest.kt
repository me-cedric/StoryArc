package app.storyarc.feature.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `background-activity`: one place says what the app is doing. The ranking, the line and the
 * life of a job are pure, so this file asserts them without a screen.
 */
class ActivityJobsTest {
    private fun job(
        id: String,
        kind: ActivityKind,
        state: ActivityState = ActivityState.Running,
        progress: ActivityProgress = ActivityProgress.Indeterminate,
        title: String = id,
        step: String? = null,
    ) = ActivityJob(id, kind, title, step, progress, state)

    @Test
    fun `no jobs give no line`() {
        assertNull(ActivityJobs.line(emptyList()))
    }

    @Test
    fun `a comic being opened leads a source read, which leads a sync, which leads downloads`() {
        val jobs = listOf(
            job("p", ActivityKind.PendingPositions),
            job("d", ActivityKind.Downloads),
            job("l", ActivityKind.LibrarySync),
            job("s", ActivityKind.SourceRead),
            job("o", ActivityKind.OpenFetch),
        )
        assertEquals("o", ActivityJobs.lead(jobs)?.id)
        assertEquals("s", ActivityJobs.lead(jobs.filter { it.id != "o" })?.id)
        assertEquals("l", ActivityJobs.lead(jobs.filter { it.id !in setOf("o", "s") })?.id)
        assertEquals("d", ActivityJobs.lead(jobs.filter { it.id in setOf("d", "p") })?.id)
    }

    @Test
    fun `a failed job leads only when nothing runs`() {
        val failed = job("f", ActivityKind.SourceRead, ActivityState.Failed)
        val running = job("r", ActivityKind.Downloads)
        assertEquals("r", ActivityJobs.lead(listOf(failed, running))?.id)
        assertEquals("f", ActivityJobs.lead(listOf(failed))?.id)
        val waiting = job("w", ActivityKind.SourceRead, ActivityState.Waiting)
        assertEquals("f", ActivityJobs.lead(listOf(waiting, failed))?.id)
    }

    @Test
    fun `the line counts the others`() {
        val jobs = listOf(job("a", ActivityKind.SourceRead), job("b", ActivityKind.Downloads), job("c", ActivityKind.LibrarySync))
        assertEquals(2, ActivityJobs.line(jobs)?.more)
        assertEquals(0, ActivityJobs.line(jobs.take(1))?.more)
    }

    @Test
    fun `a fraction is a percentage and a count is a count`() {
        assertEquals(40, ActivityProgress.Fraction(0.4f).percent)
        assertEquals(100, ActivityProgress.Fraction(1.7f).percent)
        assertEquals(0, ActivityProgress.Fraction(-1f).percent)
        assertEquals(25, ActivityProgress.Count(3, 12).percent)
        assertEquals(0, ActivityProgress.Count(0, 0).percent)
        assertNull(ActivityProgress.Indeterminate.percent)
    }

    @Test
    fun `a waiting job is grey and a failed one is marked`() {
        val waiting = ActivityJobs.line(listOf(job("w", ActivityKind.SourceRead, ActivityState.Waiting)))
        assertTrue(waiting!!.waiting)
        assertFalse(waiting.failed)
        val failed = ActivityJobs.line(listOf(job("f", ActivityKind.SourceRead, ActivityState.Failed)))
        assertTrue(failed!!.failed)
    }

    @Test
    fun `a title never holds an address or a key`() {
        val safe = ActivityText.safe("Attic http://192.168.1.4:5000/api/Plugin?apiKey=abc123 and https://x.example/a?token=zz")
        assertFalse(safe.contains("http"))
        assertFalse(safe.contains("abc123"))
        assertFalse(safe.contains("zz"))
        assertTrue(safe.startsWith("Attic"))
        assertEquals("Attic key=hidden", ActivityText.safe("Attic key=hidden"))
        assertEquals("Attic", ActivityText.safe("Attic apiKey=abc123"))
    }

    @Test
    fun `a finished job leaves and a failed job stays`() {
        val ledger = ActivityJobs()
        ledger.start(job("a", ActivityKind.SourceRead))
        ledger.start(job("b", ActivityKind.Downloads))
        ledger.finish("a")
        assertEquals(listOf("b"), ledger.jobs.value.map { it.id })
        ledger.fail("b", "No answer")
        assertEquals(ActivityState.Failed, ledger.jobs.value.single().state)
        assertEquals("No answer", ledger.jobs.value.single().step)
        ledger.dismiss("b")
        assertTrue(ledger.jobs.value.isEmpty())
    }

    @Test
    fun `an update changes one job and a start with the same id replaces it`() {
        val ledger = ActivityJobs()
        ledger.start(job("a", ActivityKind.SourceRead, title = "Attic"))
        ledger.update("a", step = "Series 3 of 40", progress = ActivityProgress.Count(3, 40))
        assertEquals("Series 3 of 40", ledger.jobs.value.single().step)
        ledger.start(job("a", ActivityKind.SourceRead, title = "Attic again"))
        assertEquals(1, ledger.jobs.value.size)
        assertEquals("Attic again", ledger.jobs.value.single().title)
        ledger.update("missing", step = "x")
        assertEquals(1, ledger.jobs.value.size)
    }

    @Test
    fun `a job title is made safe when it starts`() {
        val ledger = ActivityJobs()
        ledger.start(job("a", ActivityKind.SourceRead, title = "Attic http://h/x?apiKey=k"))
        assertEquals("Attic", ledger.jobs.value.single().title)
    }
}
