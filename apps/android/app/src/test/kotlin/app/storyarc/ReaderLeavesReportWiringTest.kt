package app.storyarc

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The system back gesture pops the reader without calling the reader's own close action, so the
 * report of a position must hang on the reader leaving the composition, not on that action.
 * A source guard, for the reason `AddSourceStartsAReadWiringTest` gives.
 */
class ReaderLeavesReportWiringTest {

    @Test
    fun `a reader that is popped reports its position to Komga and to the library sync`() {
        val code = File(androidRoot, "app/src/main/kotlin/app/storyarc/ReaderHost.kt").readText()
        val leaving = Regex("""DisposableEffect\(publication\.id\)\s*\{.*?onDispose\s*\{(.*?)\n {8}\}\n {4}\}""", RegexOption.DOT_MATCHES_ALL)
            .find(code)?.groupValues?.get(1)
        assertTrue("no DisposableEffect(publication.id) with an onDispose", leaving != null)
        assertTrue("onDispose does not report to Komga", "reportToKomga()" in leaving!!)
        assertTrue("onDispose does not start the library sync", "syncAfterLeaving(publication)" in leaving)
    }

    private companion object {
        val androidRoot: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").isFile }
            ?: error("no settings.gradle.kts above ${File("").absolutePath}")
    }
}
