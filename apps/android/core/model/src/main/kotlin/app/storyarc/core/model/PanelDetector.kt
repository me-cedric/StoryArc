package app.storyarc.core.model

import kotlin.math.abs

/** A panel as a rectangle of the detector's input pixels, right and bottom exclusive. */
data class PanelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    /** The same rectangle as fractions of an input [width] by [height], so it fits any size of the page. */
    fun within(width: Int, height: Int) = PanelRegion(
        left.toFloat() / width,
        top.toFloat() / height,
        right.toFloat() / width,
        bottom.toFloat() / height,
    )
}

/** A panel as fractions of the page, from 0 to 1. */
data class PanelRegion(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Finds the panels of a comic page from a small greyscale copy of it.
 *
 * `comic-reader` / *Panel-by-panel view*. Gutters are rows and columns near the page's border
 * colour; the page is cut at them, recursively, and the pieces are ordered by reading
 * direction. No model, no dependency. iOS's `PanelDetector` is the same algorithm.
 */
object PanelDetector {
    const val MIN_SIDE = 8
    const val MAX_SIDE = 512

    private const val TOLERANCE = 24
    private const val MIN_GUTTER = 2
    private const val MAX_PANELS = 32

    /** A row or column with at most this share (percent) of non-background pixels is a gutter. */
    private const val NOISE_PERCENT = 2
    private const val MIN_PANEL_PERCENT = 8

    /**
     * @param grey row-major 8-bit greyscale, `width * height` bytes.
     * @return the panels in reading order; empty for blank pages and for bad input.
     */
    fun detect(width: Int, height: Int, grey: ByteArray, rightToLeft: Boolean): List<PanelRect> {
        if (width !in MIN_SIDE..MAX_SIDE || height !in MIN_SIDE..MAX_SIDE) return emptyList()
        if (grey.size != width * height) return emptyList()
        return Cutter(width, height, background(width, height, grey), rightToLeft).run()
    }

    /** Which pixels are within tolerance of the colour most common on the outer ring. */
    private fun background(width: Int, height: Int, grey: ByteArray): BooleanArray {
        val buckets = IntArray(32)
        fun ring(x: Int, y: Int) = buckets[(grey[y * width + x].toInt() and 0xFF) / 8]++
        for (x in 0 until width) { ring(x, 0); ring(x, height - 1) }
        for (y in 1 until height - 1) { ring(0, y); ring(width - 1, y) }
        var best = 0
        for (b in 1 until buckets.size) if (buckets[b] > buckets[best]) best = b
        val border = best * 8 + 4
        return BooleanArray(grey.size) { abs((grey[it].toInt() and 0xFF) - border) <= TOLERANCE }
    }

    private class Cutter(
        val width: Int,
        val height: Int,
        val background: BooleanArray,
        val rightToLeft: Boolean,
    ) {
        val panels = ArrayList<PanelRect>()

        fun run(): List<PanelRect> {
            cut(PanelRect(0, 0, width, height))
            return panels
        }

        fun rowIsGutter(y: Int, x0: Int, x1: Int): Boolean {
            var ink = 0
            for (x in x0 until x1) if (!background[y * width + x]) ink++
            return ink * 100 <= NOISE_PERCENT * (x1 - x0)
        }

        fun columnIsGutter(x: Int, y0: Int, y1: Int): Boolean {
            var ink = 0
            for (y in y0 until y1) if (!background[y * width + x]) ink++
            return ink * 100 <= NOISE_PERCENT * (y1 - y0)
        }

        /** The region without the gutter lines on its four sides, or null when nothing is left. */
        fun trimmed(r: PanelRect): PanelRect? {
            var (x0, y0, x1, y1) = r
            while (y0 < y1 && rowIsGutter(y0, x0, x1)) y0++
            while (y1 > y0 && rowIsGutter(y1 - 1, x0, x1)) y1--
            while (x0 < x1 && columnIsGutter(x0, y0, y1)) x0++
            while (x1 > x0 && columnIsGutter(x1 - 1, y0, y1)) x1--
            return if (x0 < x1 && y0 < y1) PanelRect(x0, y0, x1, y1) else null
        }

        /** The first run of at least [MIN_GUTTER] gutter lines in `from until to`, as start to end. */
        fun firstRun(from: Int, to: Int, isGutter: (Int) -> Boolean): Pair<Int, Int>? {
            var i = from
            while (i < to) {
                if (!isGutter(i)) { i++; continue }
                var end = i
                while (end < to && isGutter(end)) end++
                if (end - i >= MIN_GUTTER) return i to end
                i = end
            }
            return null
        }

        fun cut(region: PanelRect) {
            if (panels.size >= MAX_PANELS) return
            val r = trimmed(region) ?: return
            val rows = firstRun(r.top, r.bottom) { rowIsGutter(it, r.left, r.right) }
            if (rows != null) {
                cut(PanelRect(r.left, r.top, r.right, rows.first))
                cut(PanelRect(r.left, rows.second, r.right, r.bottom))
                return
            }
            val columns = firstRun(r.left, r.right) { columnIsGutter(it, r.top, r.bottom) }
            if (columns != null) {
                val before = PanelRect(r.left, r.top, columns.first, r.bottom)
                val after = PanelRect(columns.second, r.top, r.right, r.bottom)
                if (rightToLeft) { cut(after); cut(before) } else { cut(before); cut(after) }
                return
            }
            // A sliver is noise: a speech balloon's tail or a page number, not a panel.
            if ((r.right - r.left) * 100 >= width * MIN_PANEL_PERCENT &&
                (r.bottom - r.top) * 100 >= height * MIN_PANEL_PERCENT
            ) {
                panels.add(r)
            }
        }
    }
}
