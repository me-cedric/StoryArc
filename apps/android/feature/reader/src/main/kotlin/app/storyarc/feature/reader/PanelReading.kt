package app.storyarc.feature.reader

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.storyarc.core.model.PanelDetector
import app.storyarc.core.model.PanelRegion
import app.storyarc.core.model.PanelWalk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Where the reader is among the panels of the pages it has opened, for `comic-reader` /
 * *Panel-by-panel view*.
 *
 * One per reader. A page is added when it becomes the current one and detection has run, and its
 * walk starts on the first panel or the last by the direction of the turn that brought the reader
 * there. [step] is what a turn asks first: true means the panel moved and the page stays.
 */
internal class PanelReading {
    private val panels = mutableStateMapOf<Int, List<PanelRegion>>()
    private val walks = mutableStateMapOf<Int, PanelWalk>()
    private var lastForward = true

    /** Whether a move between panels is animated. False under reduced motion and e-ink. */
    var animated by mutableStateOf(true)

    /** Detection finished for [page]: open it on the panel the last turn arrives at. */
    fun detected(page: Int, regions: List<PanelRegion>) {
        panels[page] = regions
        walks[page] = PanelWalk.opening(regions.size, lastForward)
    }

    /** The panel to show on [page], or null to show it whole. */
    fun focus(page: Int): PanelRegion? {
        val walk = walks[page] ?: return null
        return panels[page]?.getOrNull(walk.index)?.takeIf { walk.count >= 2 }
    }

    /** Moves to the next or previous panel of [page]. False when the page has none left. */
    fun step(page: Int, forward: Boolean): Boolean {
        val walk = walks[page]
        val moved = if (forward) walk?.next() else walk?.previous()
        if (moved == null) {
            lastForward = forward
            return false
        }
        walks[page] = moved
        return true
    }
}

/** The long side, in pixels, of the copy of a page that the detector reads. */
internal const val PANEL_DETECTION_SIDE = 160

private const val PANEL_DETECTION_MILLIS = 1500L

/**
 * The panels of this page, or none when there are fewer than two or anything goes wrong.
 *
 * Reads only a copy no longer than [PANEL_DETECTION_SIDE] pixels on a side, so the work and the
 * memory do not depend on the page, which the decoder has already bounded.
 */
internal suspend fun Bitmap.panelRegions(rightToLeft: Boolean): List<PanelRegion> =
    withContext(Dispatchers.Default) {
        withTimeoutOrNull(PANEL_DETECTION_MILLIS) {
            runCatching {
                val scale = minOf(1f, PANEL_DETECTION_SIDE / max(width, height).toFloat())
                val w = max(1, (width * scale).roundToInt())
                val h = max(1, (height * scale).roundToInt())
                val small = Bitmap.createScaledBitmap(this@panelRegions, w, h, true)
                val argb = IntArray(w * h)
                small.getPixels(argb, 0, w, 0, 0, w, h)
                val grey = ByteArray(w * h) {
                    val p = argb[it]
                    // Rec. 601 weights, in integers.
                    (((p shr 16 and 0xFF) * 299 + (p shr 8 and 0xFF) * 587 + (p and 0xFF) * 114) / 1000).toByte()
                }
                PanelDetector.detect(w, h, grey, rightToLeft).map { it.within(w, h) }.takeIf { it.size >= 2 }
            }.getOrNull()
        } ?: emptyList()
    }
