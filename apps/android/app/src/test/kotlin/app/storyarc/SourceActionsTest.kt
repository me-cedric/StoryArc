package app.storyarc

import java.io.File
import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceActionsTest {
    @Test
    fun removingASourceDeletesItsAudiobookshelfBooksAndNoOtherSources() {
        val root = File.createTempFile("abs", "").apply { delete(); mkdirs() }
        try {
            val gone = UUID.randomUUID()
            val kept = UUID.randomUUID()
            for (id in listOf(gone, kept)) File(root, "audiobookshelf/$id/li_1").apply { mkdirs() }
                .let { File(it, "000-a.mp3").writeBytes(ByteArray(4)) }

            removeAudiobookshelfBooks(root, gone)

            assertFalse(File(root, "audiobookshelf/$gone").exists())
            assertTrue(File(root, "audiobookshelf/$kept/li_1/000-a.mp3").exists())
            removeAudiobookshelfBooks(root, gone)
        } finally {
            root.deleteRecursively()
        }
    }
}
