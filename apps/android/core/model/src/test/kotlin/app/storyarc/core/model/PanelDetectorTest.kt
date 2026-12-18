package app.storyarc.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `comic-reader` / *Panel-by-panel view*. iOS's `PanelDetectorTests` is the same cases. */
class PanelDetectorTest {

    private val width = 100
    private val height = 140

    /** A white page with dark rectangles, as (left, top, right, bottom). */
    private fun page(vararg panels: PanelRect): ByteArray {
        val grey = ByteArray(width * height) { 255.toByte() }
        for (p in panels) for (y in p.top until p.bottom) for (x in p.left until p.right) {
            grey[y * width + x] = 60
        }
        return grey
    }

    private fun detect(grey: ByteArray, rightToLeft: Boolean = false) =
        PanelDetector.detect(width, height, grey, rightToLeft)

    private val topLeft = PanelRect(6, 6, 47, 67)
    private val topRight = PanelRect(53, 6, 94, 67)
    private val bottomLeft = PanelRect(6, 73, 47, 134)
    private val bottomRight = PanelRect(53, 73, 94, 134)
    private val grid = page(topLeft, topRight, bottomLeft, bottomRight)

    @Test
    fun `a two by two grid reads left to right, top to bottom`() {
        assertEquals(listOf(topLeft, topRight, bottomLeft, bottomRight), detect(grid))
    }

    @Test
    fun `a right to left page reads each row from the right`() {
        assertEquals(listOf(topRight, topLeft, bottomRight, bottomLeft), detect(grid, rightToLeft = true))
    }

    @Test
    fun `a splash page is one panel`() {
        val splash = PanelRect(6, 6, 94, 134)
        assertEquals(listOf(splash), detect(page(splash)))
    }

    @Test
    fun `a wide panel over two narrow ones`() {
        val wide = PanelRect(6, 6, 94, 60)
        val left = PanelRect(6, 66, 47, 134)
        val right = PanelRect(53, 66, 94, 134)
        assertEquals(listOf(wide, left, right), detect(page(wide, left, right)))
        assertEquals(listOf(wide, right, left), detect(page(wide, left, right), rightToLeft = true))
    }

    @Test
    fun `a page with no gutters is not split`() {
        val noise = ByteArray(width * height) { (((it % width) * 37 + (it / width) * 91) % 200 + 20).toByte() }
        assertTrue(detect(noise).size < 2)
    }

    @Test
    fun `a one pixel gap is not a gutter`() {
        val a = PanelRect(6, 6, 49, 134)
        val b = PanelRect(50, 6, 94, 134)
        assertEquals(1, detect(page(a, b)).size)
    }

    @Test
    fun `a blank page finds nothing`() {
        assertTrue(detect(ByteArray(width * height) { 255.toByte() }).isEmpty())
    }

    @Test
    fun `bad input finds nothing`() {
        assertTrue(PanelDetector.detect(width, height, ByteArray(10), false).isEmpty())
        assertTrue(PanelDetector.detect(4, 4, ByteArray(16), false).isEmpty())
        assertTrue(PanelDetector.detect(600, 10, ByteArray(6000), false).isEmpty())
    }

    @Test
    fun `a rectangle is reported in the unit square`() {
        val unit = topRight.within(width, height)
        assertEquals(0.53f, unit.left, 0.0001f)
        assertEquals(94f / 100f, unit.right, 0.0001f)
        assertEquals(6f / 140f, unit.top, 0.0001f)
    }
}
