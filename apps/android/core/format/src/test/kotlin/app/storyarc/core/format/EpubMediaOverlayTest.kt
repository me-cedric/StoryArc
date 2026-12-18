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
    fun `audio whose bytes pass the cap is refused whatever its entry declares`() = runTest {
        val directory = Files.createTempDirectory("overlay").toFile()
        try {
            val book = EpubReader.open(FileSource(declaringNoSize("narrated.epub", "OEBPS/audio/a1.wav", directory)))
            try {
                book.overlayAudio("OEBPS/audio/a1.wav", directory, maxBytes = 1000)
                fail("expected a refusal")
            } catch (_: EpubException.Malformed) {
            }
            assertEquals(8044L, book.overlayAudio("OEBPS/audio/a1.wav", directory, maxBytes = 9000).length())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `two paths that differ only by a slash and an underscore do not share a file`() = runTest {
        val directory = Files.createTempDirectory("overlay").toFile()
        try {
            // The name that the old scheme gave this path, holding the audio of another entry.
            File(directory, "OEBPS_audio_a1.wav").writeText("not this one")
            val copy = reader("narrated.epub").overlayAudio("OEBPS/audio/a1.wav", directory)
            assertEquals(8044L, copy.length())
        } finally {
            directory.deleteRecursively()
        }
    }

    /** A copy of a corpus book whose central directory declares size 0 for [entry]. */
    private fun declaringNoSize(book: String, entry: String, into: File): File {
        val bytes = FixtureCorpus.file("ebooks/$book").readBytes()
        for (at in 0 until bytes.size - 46) {
            val isHeader = bytes[at] == 0x50.toByte() && bytes[at + 1] == 0x4B.toByte() &&
                bytes[at + 2] == 1.toByte() && bytes[at + 3] == 2.toByte()
            val nameLength = (bytes[at + 28].toInt() and 0xFF) or ((bytes[at + 29].toInt() and 0xFF) shl 8)
            if (isHeader && String(bytes, at + 46, nameLength) == entry) {
                for (offset in 24..27) bytes[at + offset] = 0
                return File(into, "forged.epub").also { it.writeBytes(bytes) }
            }
        }
        error("no entry $entry")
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
