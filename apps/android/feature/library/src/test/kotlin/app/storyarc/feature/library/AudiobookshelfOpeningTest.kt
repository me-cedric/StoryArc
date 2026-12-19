package app.storyarc.feature.library

import app.storyarc.core.audiobookshelf.AbsOrigin
import app.storyarc.core.audiobookshelf.AudiobookshelfClient
import app.storyarc.core.model.AudiobookshelfAccount
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import kotlinx.coroutines.runBlocking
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

    @Test
    fun aRemovedSourceKeepsNoAccountSoNoSaveReachesItsServer() = runBlocking {
        var pushes = 0
        val session = AudiobookshelfSession { pushes++; AudiobookshelfClient() }
        val account = AudiobookshelfAccount("http://127.0.0.1:1", "root", "tok")
        for (source in listOf("gone", "kept")) {
            session.opened("book-$source", account, AbsOrigin(source, "li_1", listOf(1.0)), null, hadLocal = true, answered = true)
        }
        val record = ReadingProgress(PublicationIdentity(contentDigest = "a"), ReadingPosition.Listening(0, 1, 0, 1_000), updatedAtEpochMillis = 1L)

        session.forget("gone")
        session.saved("book-gone", record)
        assertEquals(0, pushes)
        session.saved("book-kept", record)
        assertEquals(1, pushes)
    }
}
