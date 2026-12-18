package app.storyarc.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `page-transitions` / *E-ink screen setting*. */
class EInkChoicesTest {

    private fun choices(chosen: PageTransition, eInk: Boolean) =
        TransitionChoices(chosen, ScrollAxis.VERTICAL, reduceMotion = false, canCurl = true, eInk = eInk)

    @Test
    fun `every paged mode runs as slide, and the stored choice stays`() {
        listOf(PageTransition.PAGE_CURL, PageTransition.SLIDE, PageTransition.FAST_FADE).forEach {
            val on = choices(it, eInk = true)
            assertEquals(PageTransition.SLIDE, on.effective)
            assertEquals(it, on.chosen)
        }
    }

    @Test
    fun `a scroll choice stays a scroll`() {
        assertEquals(PageTransition.VERTICAL_SCROLL, choices(PageTransition.VERTICAL_SCROLL, true).effective)
    }

    @Test
    fun `the animated rows are listed as unavailable with a reason`() {
        val on = choices(PageTransition.SLIDE, eInk = true)
        listOf(PageTransition.PAGE_CURL, PageTransition.SLIDE, PageTransition.FAST_FADE).forEach {
            assertEquals(TransitionUnavailability.REDUCE_MOTION, on.unavailable[it])
        }
        assertTrue(on.isAvailable(PageTransition.VERTICAL_SCROLL))
    }

    @Test
    fun `off changes nothing`() {
        val off = choices(PageTransition.PAGE_CURL, eInk = false)
        assertEquals(PageTransition.PAGE_CURL, off.effective)
        assertFalse(off.unavailable.isNotEmpty())
    }

    @Test
    fun `the setting is off by default`() {
        assertFalse(AppSettings().eInkReading)
    }
}
