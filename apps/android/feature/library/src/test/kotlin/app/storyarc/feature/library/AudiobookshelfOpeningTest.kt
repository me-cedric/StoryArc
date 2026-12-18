package app.storyarc.feature.library

import app.storyarc.core.audiobookshelf.AbsOrigin
import app.storyarc.core.format.AudiobookFolder
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The same cases as iOS's `AudiobookshelfOpeningTests`. */
class AudiobookshelfOpeningTest {
    @Test
    fun aServerIdIsAFolderNameOnlyWhenNothingInItClimbs() {
        assertEquals("li_abc-1", AudiobookshelfOpening.folderName("li_abc-1"))
        assertNull(AudiobookshelfOpening.folderName(""))
        assertNull(AudiobookshelfOpening.folderName(".."))
        assertNull(AudiobookshelfOpening.folderName("a/b"))
        assertNull(AudiobookshelfOpening.folderName("a\\b"))
    }

    @Test
    fun aFileNameFromTheServerIsOnePartOfAPath() {
        assertEquals("a_b.mp3", AudiobookshelfOpening.partName("a/b.mp3"))
        assertEquals("_passwd", AudiobookshelfOpening.partName("../passwd"))
        assertEquals("part", AudiobookshelfOpening.partName(".."))
    }

    @Test
    fun linkedFilesPlayInTheServersOrderAndTheOriginFileIsNotAPart() {
        val root = File.createTempFile("abs", "").apply { delete(); mkdirs() }
        try {
            val store = File(root, "store").apply { mkdirs() }
            val folder = File(root, "book").apply { mkdirs() }
            // Named so the name order and the server order differ: the number prefix decides.
            val files = listOf("zz-second.mp3", "aa-first.mp3").mapIndexed { index, name ->
                val landed = File(store, "dl$index").apply { writeBytes(ByteArray(8)) }
                AudiobookshelfOpening.link(landed, File(folder, "%03d-%s".format(index + 1, name)))
                name
            }
            AbsOrigin("s", "li_1", listOf(1.0, 2.0)).write(folder)

            val parts = AudiobookFolder.open(folder).parts
            assertEquals(2, parts.size)
            assertEquals(files.map { "%03d-%s".format(files.indexOf(it) + 1, it) }, parts.map { it.path })
        } finally {
            root.deleteRecursively()
        }
    }
}
