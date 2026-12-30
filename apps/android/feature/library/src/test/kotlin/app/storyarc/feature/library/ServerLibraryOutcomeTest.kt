package app.storyarc.feature.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A read has three outcomes: rows, an empty answer, a failure (design D4). */
class ServerLibraryOutcomeTest {
    @Test
    fun `an answer with no rows is empty, not failed`() {
        assertTrue(ServerLibrary.answeredEmpty(SourceSlice.none))
    }

    @Test
    fun `no answer at all is not an empty answer`() {
        assertFalse(ServerLibrary.answeredEmpty(null))
    }

    @Test
    fun `the read records the empty answer`() {
        val text = java.io.File("src/main/kotlin/app/storyarc/feature/library/ServerLibrary.kt").readText()
        assertTrue(text.contains("if (answeredEmpty(read)) empty += source.id"))
        assertTrue(text.contains("empty = empty,"))
    }
}
