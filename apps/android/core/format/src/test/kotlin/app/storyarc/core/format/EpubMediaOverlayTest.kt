package app.storyarc.core.format

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Reads the shared corpus. iOS's `EpubMediaOverlayTests` asserts the same cases. */
class EpubMediaOverlayTest {
    private suspend fun reader(name: String) =
        EpubReader.open(FileSource(FixtureCorpus.file("ebooks/$name")))

    @Test
    fun `the narrated fixtures give the passages the manifest names`() = runTest {
        for (name in listOf("narrated.epub", "overlay-hostile.epub")) {
            val got = reader(name).mediaOverlay().passages
            val want = FixtureCorpus.overlayPassages(name)
            assertEquals(name, want.map { it.text }, got.map { it.resource + (it.fragment?.let { f -> "#$f" } ?: "") })
            assertEquals(name, want.map { it.audio }, got.map { it.audio })
            assertEquals(name, want.map { it.begin }, got.map { it.begin })
            assertEquals(name, want.map { it.end }, got.map { it.end ?: -1.0 })
        }
    }

    @Test
    fun `a book with no SMIL entry has no narration`() = runTest {
        val plain = reader("fixture.epub")
        assertFalse(plain.hasMediaOverlay)
        assertTrue(plain.mediaOverlay().isEmpty)
        assertTrue(reader("narrated.epub").hasMediaOverlay)
    }

    @Test
    fun `audio is copied out of the container, once`() = runTest {
        val directory = Files.createTempDirectory("overlay").toFile()
        try {
            val book = reader("narrated.epub")
            val first = book.overlayAudio("OEBPS/audio/a1.wav", directory)
            assertEquals(8044L, first.length())
            assertEquals(first, book.overlayAudio("OEBPS/audio/a1.wav", directory))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `an entry that is not in the container is refused`() = runTest {
        val book = reader("narrated.epub")
        try {
            book.overlayAudio("OEBPS/audio/none.wav", File(requireNotNull(System.getProperty("java.io.tmpdir"))))
            fail("expected a refusal")
        } catch (_: EpubException.Malformed) {
        }
    }
}
