package app.storyarc

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * `komga-server`: removing a Komga source forgets its origin map and its unsent writes. Both
 * removal paths of `SettingsHost.kt` (the list's swipe and the detail screen's action) call
 * `KomgaProgressStore.forget`. A source guard, for the reason `AddSourceStartsAReadWiringTest` gives.
 */
class KomgaSourceRemovalWiringTest {

    @Test
    fun `each removal path forgets the Komga state of the source`() {
        val code = File(androidRoot, "app/src/main/kotlin/app/storyarc/SettingsHost.kt").readText()
        val removals = Regex("""host\.library\.removeSource\(""").findAll(code).count()
        val forgets = Regex("""dependencies\.komgaProgress\.forget\(source\.id\.toString\(\)\)""")
            .findAll(code).count()
        assertEquals("every removeSource call is followed by a forget", removals, forgets)
        assertEquals(2, removals)
    }

    private companion object {
        val androidRoot: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").isFile }
            ?: error("no settings.gradle.kts above ${File("").absolutePath}")
    }
}
