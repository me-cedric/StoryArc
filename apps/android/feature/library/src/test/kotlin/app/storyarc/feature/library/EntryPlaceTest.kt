package app.storyarc.feature.library

import app.storyarc.core.kavita.KavitaChapter
import app.storyarc.core.kavita.KavitaVolume
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * `kavita-server` 3.5: a reading-list entry with a `0` library or volume gets the real one
 * before its origin is stored, and a server that does not answer leaves the zero, which keeps
 * the position on the device.
 */
class EntryPlaceTest {
    private val volumes = listOf(
        KavitaVolume(id = 11, chapters = listOf(KavitaChapter(id = 100))),
        KavitaVolume(id = 12, chapters = listOf(KavitaChapter(id = 200))),
    )

    private fun place(
        libraryId: Int = 0,
        volumeId: Int = 0,
        asked: MutableList<String> = mutableListOf(),
        answer: suspend (Int) -> List<KavitaVolume> = { volumes },
        library: suspend (Int) -> Int = { 4 },
    ) = runBlocking {
        EntryPlace.resolve(
            libraryId, volumeId, chapterId = 200, seriesId = 7,
            volumes = { asked += "volumes"; answer(it) },
            libraryOf = { asked += "library"; library(it) },
        )
    }

    @Test
    fun `a list item that names both asks nothing`() {
        val asked = mutableListOf<String>()
        assertEquals(EntryPlace(2, 516), place(libraryId = 2, volumeId = 516, asked = asked))
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `a zero volume is the volume that holds the chapter`() {
        assertEquals(EntryPlace(2, 12), place(libraryId = 2))
    }

    @Test
    fun `a zero library is the series' library`() {
        assertEquals(EntryPlace(4, 516), place(volumeId = 516))
    }

    @Test
    fun `a server that does not answer leaves the zero`() {
        val place = place(answer = { throw IOException("down") }, library = { throw IOException("down") })
        assertEquals(EntryPlace(0, 0), place)
    }

    @Test
    fun `a chapter no volume holds leaves the volume at zero`() {
        assertEquals(EntryPlace(4, 0), place(answer = { emptyList() }))
    }
}
