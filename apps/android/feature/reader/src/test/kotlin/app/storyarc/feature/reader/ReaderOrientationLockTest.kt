package app.storyarc.feature.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * From API 37 the system ignores an orientation request on a screen 600 dp wide or more, so
 * the reader does not offer a lock there.
 */
class ReaderOrientationLockTest {
    @Test
    fun `a phone is offered the lock`() {
        assertTrue(systemHonoursOrientation(smallestWidthDp = 599))
    }

    @Test
    fun `a large screen is not`() {
        assertFalse(systemHonoursOrientation(smallestWidthDp = 600))
        assertFalse(systemHonoursOrientation(smallestWidthDp = 840))
    }
}
