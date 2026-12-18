package app.storyarc.core.format

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/**
 * OPDS-PSE: a page stream is read through the same seam as an archive.
 * iOS's `PageStreamArchiveTests` asserts the same cases.
 */
class PageStreamArchiveTest {

    @Test
    fun listsOnePagePerCountInOrder() {
        val archive = PageStreamArchive(3) { ByteArray(0) }
        assertEquals(3, archive.pages.size)
        assertEquals(3, archive.pages.map { it.path }.toSet().size)
        assertEquals(archive.pages, PageOrdering.sorted(archive.pages))
        assertEquals(archive.pages.first(), archive.coverPage)
    }

    @Test
    fun fetchesOnlyThePageAsked() = runTest {
        val asked = mutableListOf<Int>()
        val archive = PageStreamArchive(5) { index ->
            asked += index
            byteArrayOf(index.toByte())
        }
        assertArrayEquals(byteArrayOf(3), archive.data(archive.pages[3]))
        assertEquals(listOf(3), asked)
    }

    @Test
    fun refusesAPageOverTheLimitAndKeepsTheOthers() = runTest {
        val archive = PageStreamArchive(2) { index ->
            if (index == 0) ByteArray(PageStreamArchive.MAX_PAGE_BYTES + 1) else byteArrayOf(1)
        }
        try {
            archive.data(archive.pages[0])
            fail("an oversize page must be refused")
        } catch (_: PageStreamException.TooLarge) {
        }
        assertArrayEquals(byteArrayOf(1), archive.data(archive.pages[1]))
    }

    @Test
    fun aFailingPageFailsOnlyThatPage() = runTest {
        val archive = PageStreamArchive(2) { index ->
            if (index == 0) throw java.io.IOException("down") else byteArrayOf(9)
        }
        try {
            archive.data(archive.pages[0])
            fail("the failing page must throw")
        } catch (_: java.io.IOException) {
        }
        assertArrayEquals(byteArrayOf(9), archive.data(archive.pages[1]))
    }

    @Test
    fun aPageThatIsNotInTheListIsUnreadable() = runTest {
        val archive = PageStreamArchive(1) { byteArrayOf(1) }
        try {
            archive.data(PageEntry("0007"))
            fail("a page outside the list must be unreadable")
        } catch (_: ComicArchiveException.Unreadable) {
        }
    }

    @Test
    fun aRegisteredSchemeOpensStraightToAnArchive() = runTest {
        PublicationAccess.registerArchive("storyarc-test-stream") { PageStreamArchive(2) { byteArrayOf(1) } }
        val archive = PublicationAccess.registeredArchive("storyarc-test-stream://x")
        assertEquals(2, archive?.pages?.size)
    }
}
