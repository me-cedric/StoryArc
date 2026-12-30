package app.storyarc.feature.library

import app.storyarc.core.model.SourceProbe
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `source-lifecycle`: a first read that fails once is asked again on the backoff schedule,
 * without a trigger from the network or the foreground. Twin of iOS `SourceRetryTests`.
 */
class SourceRetryTest {
    private fun run(answers: List<Boolean>): Pair<List<Long>, Int> {
        val waits = mutableListOf<Long>()
        var reads = 0
        runBlocking {
            ReadRetry.whileFailing(wait = { waits += it }) { answers.getOrElse(reads++) { false } }
        }
        return waits to reads
    }

    @Test
    fun `a failure is read again after the first backoff delay`() {
        val (waits, reads) = run(listOf(false))

        assertEquals(listOf(SourceProbe.delayAfter(1)), waits)
        assertEquals(1, reads)
    }

    @Test
    fun `it keeps asking on the probe schedule until a read has nothing left to retry`() {
        val (waits, reads) = run(listOf(true, true, false))

        assertEquals(listOf(1, 2, 3).map(SourceProbe::delayAfter), waits)
        assertEquals(3, reads)
    }

    @Test
    fun `it gives up after the attempts and leaves the rest to Try again`() {
        val (waits, reads) = run(List(20) { true })

        assertEquals(ReadRetry.ATTEMPTS, reads)
        assertEquals((1..ReadRetry.ATTEMPTS).map(SourceProbe::delayAfter), waits)
    }

    @Test
    fun `a read that retries is wired from readServers`() {
        val code = File(
            requireNotNull(System.getProperty("storyarc.library.projectDir")),
            "src/main/kotlin/app/storyarc/feature/library/LibraryViewModel.kt",
        ).readText()

        assertTrue(code.contains("ReadRetry.whileFailing"))
        assertTrue(code.contains("reading.failed.values.any { it.retries }"))
    }
}
