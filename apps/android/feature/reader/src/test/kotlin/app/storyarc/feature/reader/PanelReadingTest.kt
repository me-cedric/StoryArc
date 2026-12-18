package app.storyarc.feature.reader

import app.storyarc.core.model.PanelRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `comic-reader` / *Panel-by-panel view*: what a turn does across a page boundary. */
class PanelReadingTest {

    private val a = PanelRegion(0f, 0f, 1f, 0.5f)
    private val b = PanelRegion(0f, 0.5f, 1f, 1f)

    @Test
    fun `a forward turn visits each panel, then leaves the page`() {
        val reading = PanelReading()
        reading.detected(0, listOf(a, b))
        assertEquals(a, reading.focus(0))
        assertTrue(reading.step(0, forward = true))
        assertEquals(b, reading.focus(0))
        assertFalse(reading.step(0, forward = true))
    }

    @Test
    fun `after leaving backward the next page opens on its last panel`() {
        val reading = PanelReading()
        reading.detected(1, listOf(a, b))
        assertFalse(reading.step(1, forward = false))
        reading.detected(0, listOf(a, b))
        assertEquals(b, reading.focus(0))
    }

    @Test
    fun `a page with fewer than two panels shows whole and turns at once`() {
        val reading = PanelReading()
        reading.detected(0, emptyList())
        assertNull(reading.focus(0))
        assertFalse(reading.step(0, forward = true))
        assertFalse(reading.step(7, forward = true))
    }
}
