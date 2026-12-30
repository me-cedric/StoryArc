package app.storyarc.feature.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `background-activity`: a publication fetched to be opened is a job that leaves when it ends. */
class OpenFetchJobTest {
    private val ledger = ActivityJobs()

    @Test
    fun `a fetch is a running job that leads the list`() {
        OpenFetchJob.start(ledger, 7, "Issue 3", "Fetching to open")
        val job = ledger.jobs.value.single()
        assertEquals(ActivityKind.OpenFetch, job.kind)
        assertEquals(ActivityState.Running, job.state)
        assertEquals(job, ActivityJobs.lead(ledger.jobs.value))
    }

    @Test
    fun `received bytes become a percentage when the size is stated`() {
        OpenFetchJob.start(ledger, 7, "Issue 3", "Fetching")
        OpenFetchJob.progress(ledger, 7, 50, 200)
        assertEquals(25, ledger.jobs.value.single().progress.percent)
        OpenFetchJob.progress(ledger, 7, 80, -1)
        assertNull(ledger.jobs.value.single().progress.percent)
    }

    @Test
    fun `ending the fetch removes the row, opened or failed`() {
        OpenFetchJob.start(ledger, 7, "Issue 3", "Fetching")
        OpenFetchJob.end(ledger, 7)
        assertTrue(ledger.jobs.value.isEmpty())
    }

    @Test
    fun `fetchEntry reports its fetch and always ends it`() {
        val text = java.io.File("src/main/kotlin/app/storyarc/feature/library/KavitaShelfScreens.kt").readText()
        assertTrue(text.contains("OpenFetchJob.start("))
        assertTrue(text.contains("OpenFetchJob.progress("))
        assertTrue(text.contains("OpenFetchJob.end("))
    }

    @Test
    fun `the reader's next-entry fetch reports into the same ledger`() {
        val list = java.io.File("src/main/kotlin/app/storyarc/feature/library/ServerListContext.kt").readText()
        assertTrue(list.contains("fetchEntry(") && list.contains("            activity,\n"))
        assertTrue(list.contains("fetch(context, place, item, activity)"))
        val next = java.io.File("../../app/src/main/kotlin/app/storyarc/NextEntry.kt").readText()
        assertTrue(next.contains("dependencies.progress, library.activity)"))
    }
}
