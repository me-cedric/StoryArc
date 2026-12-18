package app.storyarc.feature.library

import app.storyarc.core.komga.KomgaBook
import app.storyarc.core.komga.KomgaMedia
import app.storyarc.core.komga.KomgaPage
import app.storyarc.core.komga.KomgaReadProgress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as iOS's `KomgaBrowseTests`. */
class KomgaBrowseTest {
    private fun book(id: String, progress: KomgaReadProgress? = null, status: String = "READY") =
        KomgaBook(id = id, media = KomgaMedia(status = status, pagesCount = 20), readProgress = progress)

    @Test
    fun aBooksStateComesFromItsProgress() {
        assertEquals(KomgaBooks.ReadState.UNREAD, KomgaBooks.state(book("a")))
        assertEquals(KomgaBooks.ReadState.UNREAD, KomgaBooks.state(book("a", KomgaReadProgress(page = 0))))
        assertEquals(KomgaBooks.ReadState.IN_PROGRESS, KomgaBooks.state(book("a", KomgaReadProgress(page = 4))))
        assertEquals(KomgaBooks.ReadState.READ, KomgaBooks.state(book("a", KomgaReadProgress(page = 20, completed = true))))
    }

    @Test
    fun continueIsTheFirstUnreadBookTheServerCanServe() {
        val books = listOf(
            book("1", KomgaReadProgress(page = 20, completed = true)),
            book("2", status = "ERROR"),
            book("3", KomgaReadProgress(page = 4)),
            book("4"),
        )
        assertEquals("3", KomgaBooks.continueTarget(books)?.id)
        assertNull(KomgaBooks.continueTarget(books.take(1)))
    }

    @Test
    fun aPagerAsksForPagesInOrderAndNeverShowsARowTwice() = runBlocking {
        val asked = mutableListOf<Int>()
        val pager = KomgaPager<KomgaBook>({ it.id }) { page ->
            asked += page
            if (page == 0) {
                KomgaPage(listOf(book("a"), book("b")), number = 0, last = false)
            } else {
                // A server that shifted between two pages repeats "b".
                KomgaPage(listOf(book("b"), book("c")), number = 1, last = true)
            }
        }
        pager.loadNext()
        assertTrue(pager.hasMore)
        pager.loadNext()
        assertFalse(pager.hasMore)
        pager.loadNext()
        assertEquals(listOf(0, 1), asked)
        assertEquals(listOf("a", "b", "c"), pager.items.map { it.id })
    }

    @Test
    fun aFailureIsKeptAndThePageIsAskedForAgain() = runBlocking {
        var failing = true
        val pager = KomgaPager<KomgaBook>({ it.id }) {
            if (failing) throw app.storyarc.core.komga.KomgaError.Unreachable
            KomgaPage(listOf(book("a")), last = true)
        }
        pager.loadNext()
        assertTrue(pager.failure != null)
        assertTrue(pager.items.isEmpty())
        failing = false
        pager.loadNext()
        assertNull(pager.failure)
        assertEquals(1, pager.items.size)
    }
}
