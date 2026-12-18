package app.storyarc.feature.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import app.storyarc.core.model.PageFit
import app.storyarc.core.model.PanelRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The arithmetic behind pinch and double-tap.
 *
 * `comic-reader` asks for zoom "about the pinch centre" and panning "within
 * bounds". Both are sign-sensitive: get one wrong and the page leaves the screen,
 * which is exactly the kind of thing a screenshot of a solid-colour fixture will
 * not catch.
 */
class PageZoomTest {

    private val screen = IntSize(1000, 2000)
    private val centre = Offset(500f, 1000f)

    /** A page that exactly fills the screen: no letterboxing to reason about. */
    private val page = PageBounds.of(image = IntSize(1000, 2000), area = screen)

    /**
     * A tall page on a wide screen, so the artwork is narrower than the viewport.
     * This is the case the bounds used to get wrong.
     */
    private val letterboxed = PageBounds.of(image = IntSize(500, 2000), area = screen)

    @Test
    fun `a fitted page has nowhere to pan to`() {
        val zoom = PageZoom().pinched(centre, zoomChange = 1f, pan = Offset(300f, 300f), page)
        assertEquals(PageZoom.FIT, zoom.scale, 0.001f)
        assertEquals(Offset.Zero, zoom.offset)
        assertFalse(zoom.isMagnified)
    }

    @Test
    fun `pinching at the centre magnifies without shifting`() {
        val zoom = PageZoom().pinched(centre, zoomChange = 2f, pan = Offset.Zero, page)
        assertEquals(2f, zoom.scale, 0.001f)
        assertEquals(Offset.Zero, zoom.offset)
    }

    @Test
    fun `pinching off-centre keeps the point under the fingers still`() {
        val point = Offset(250f, 500f)
        val zoom = PageZoom().pinched(point, zoomChange = 2f, pan = Offset.Zero, page)

        // Where the content that was under `point` ends up: the page is scaled
        // about its own centre, then translated.
        val landed = centre + (point - centre) * zoom.scale + zoom.offset
        assertEquals(point.x, landed.x, 0.5f)
        assertEquals(point.y, landed.y, 0.5f)
    }

    @Test
    fun `zoom never goes below fit or above the ceiling`() {
        assertEquals(
            PageZoom.FIT,
            PageZoom().pinched(centre, zoomChange = 0.1f, pan = Offset.Zero, page).scale,
            0.001f,
        )
        assertEquals(
            PageZoom.MAXIMUM,
            PageZoom().pinched(centre, zoomChange = 100f, pan = Offset.Zero, page).scale,
            0.001f,
        )
    }

    @Test
    fun `panning cannot drag the page off the screen`() {
        val magnified = PageZoom().pinched(centre, zoomChange = 2f, pan = Offset.Zero, page)
        val dragged = magnified.pinched(centre, zoomChange = 1f, pan = Offset(9_000f, 9_000f), page)

        // At 2x the page is twice the screen, so half of it can move past either
        // edge — no further.
        assertEquals(screen.width / 2f, dragged.offset.x, 0.001f)
        assertEquals(screen.height / 2f, dragged.offset.y, 0.001f)
    }

    @Test
    fun `a letterboxed page cannot be dragged past its own artwork`() {
        // 500 x 2000 in a 1000 x 2000 screen fits to 500 wide, so at 2x the artwork
        // is exactly the screen's width and has no horizontal slack at all. Bounds
        // taken from the viewport instead would have allowed 500 points of drag,
        // which walks the page off the edge.
        val magnified = PageZoom().pinched(centre, 2f, Offset.Zero, letterboxed)
        val dragged = magnified.pinched(centre, 1f, Offset(9_000f, 9_000f), letterboxed)

        assertEquals(0f, dragged.offset.x, 0.001f)
        assertEquals(1000f, dragged.offset.y, 0.001f)
    }

    @Test
    fun `fit-to-width opens at the top of the page, magnified`() {
        // `comic-reader`: the next page "returns to the top of the page in reading
        // order". A page opened in the middle of its own first panel reads as a
        // scroll position left over from somewhere else.
        val zoom = PageZoom.fitting(PageFit.WIDTH, letterboxed)

        assertEquals(2f, zoom.scale, 0.001f)
        assertEquals(0f, zoom.offset.x, 0.001f)
        assertEquals(letterboxed.slack(zoom.scale).y, zoom.offset.y, 0.001f)
    }

    @Test
    fun `fit-to-screen opens where it always did`() {
        val zoom = PageZoom.fitting(PageFit.SCREEN, letterboxed)
        assertEquals(PageZoom.FIT, zoom.scale, 0.001f)
        assertEquals(Offset.Zero, zoom.offset)
    }

    @Test
    fun `a fit taken before the page was measured carries nothing forward`() {
        // The iOS reader had a defect here worth pinning on this side too. There, a fit
        // computed against a viewport of zero was *recorded as applied*, so nothing ever
        // retried it and the page stayed at its own pixel size in a corner. Compose has no
        // such record — the zoom is keyed on the size `onSizeChanged` reports, which is
        // only ever a size the layout really has — but that only helps if the fit taken
        // before the first measurement is harmless. This is what makes it harmless.
        val unmeasured = PageBounds.of(image = IntSize(500, 2000), area = IntSize.Zero)
        val early = PageZoom.fitting(PageFit.WIDTH, unmeasured)

        assertEquals(PageZoom.FIT, early.scale, 0.001f)
        assertEquals(Offset.Zero, early.offset)
        assertFalse(early.isMagnified)

        // And the fit taken once there is a size is the real one, unaffected by it.
        assertEquals(2f, PageZoom.fitting(PageFit.WIDTH, letterboxed).scale, 0.001f)
    }

    @Test
    fun `a page with no pixels is fitted to nothing rather than to a division by zero`() {
        val undecoded = PageBounds.of(image = IntSize.Zero, area = screen)

        assertEquals(0f, undecoded.fittedWidth, 0.001f)
        assertEquals(Offset.Zero, undecoded.slack(PageZoom.MAXIMUM))
        assertEquals(PageZoom.FIT, PageZoom.fitting(PageFit.ORIGINAL, undecoded).scale, 0.001f)
    }

    @Test
    fun `a double tap magnifies about the tapped point`() {
        val point = Offset(250f, 500f)
        val zoom = PageZoom().doubleTapped(point, page, PageFit.SCREEN)

        assertEquals(PageZoom.DOUBLE_TAP, zoom.scale, 0.001f)
        assertTrue(zoom.isMagnified)
        // The tapped content moves towards the middle of the screen rather than
        // staying at the edge.
        val landed = centre + (point - centre) * zoom.scale + zoom.offset
        assertTrue("expected $landed to be nearer the centre", (landed - centre).getDistance() < 250f)
    }

    @Test
    fun `a second double tap returns to fit`() {
        val magnified = PageZoom().doubleTapped(Offset(250f, 500f), page, PageFit.SCREEN)
        val fitted = magnified.doubleTapped(Offset(250f, 500f), page, PageFit.SCREEN)

        assertEquals(PageZoom.FIT, fitted.scale, 0.001f)
        assertEquals(Offset.Zero, fitted.offset)
    }

    @Test
    fun `from fit-to-width, a double tap zooms in rather than out to fit-to-screen`() {
        // D5: before this, comparing against a fixed 1 read fit-to-width (scale 2 on
        // this letterboxed page) as already magnified, so the very first double-tap
        // zoomed *out* to fit-to-screen instead of in.
        val startingAtFitToWidth = PageZoom.fitting(PageFit.WIDTH, letterboxed)
        val zoom = startingAtFitToWidth.doubleTapped(Offset(250f, 500f), letterboxed, PageFit.WIDTH)

        assertTrue(zoom.scale > startingAtFitToWidth.scale)
        assertEquals(startingAtFitToWidth.scale * PageZoom.DOUBLE_TAP, zoom.scale, 0.001f)
    }

    @Test
    fun `from fit-to-width, a double tap centres the content under the finger`() {
        // At fit-to-width the screen point is not the page point: the fit's own scale and
        // offset sit between them. Centring the screen point magnified the wrong panel.
        val atFit = PageZoom.fitting(PageFit.WIDTH, letterboxed)
        val tapped = Offset(500f, 700f)
        val content = atFit.unprojected(tapped, letterboxed)
        val zoom = atFit.doubleTapped(tapped, letterboxed, PageFit.WIDTH)

        assertEquals(content.x, zoom.unprojected(centre, letterboxed).x, 0.5f)
        assertEquals(content.y, zoom.unprojected(centre, letterboxed).y, 0.5f)
    }

    @Test
    fun `a second double tap from fit-to-width returns to fit-to-width, not fit-to-screen`() {
        val startingAtFitToWidth = PageZoom.fitting(PageFit.WIDTH, letterboxed)
        val zoomedIn =
            startingAtFitToWidth.doubleTapped(Offset(250f, 500f), letterboxed, PageFit.WIDTH)
        val backToFit = zoomedIn.doubleTapped(Offset(250f, 500f), letterboxed, PageFit.WIDTH)

        assertEquals(startingAtFitToWidth.scale, backToFit.scale, 0.001f)
        assertEquals(startingAtFitToWidth.offset, backToFit.offset)
    }

    // D6: "zoom level" means the pinched scale, and fit-to-width carries it to the
    // next page rather than resetting on every turn. iOS's `PageFittingTests`'
    // `openingScale`/`openingXOffset` cases assert the same table.

    @Test
    fun `openingScale carries a pinch as a multiple of the next page's own fit`() {
        assertEquals(3f, PageZoom.openingScale(fitScale = 2f, carried = 1.5f, mode = PageFit.WIDTH), 0.001f)
    }

    @Test
    fun `a page left at its fit carries nothing into a page of another shape`() {
        // A raw scale carried page A's fit-to-width (2) into page B, whose own fit is
        // 1.5, and opened B magnified although nobody pinched.
        assertEquals(1.5f, PageZoom.openingScale(fitScale = 1.5f, carried = 1f, mode = PageFit.WIDTH), 0.001f)
        assertEquals(1.5f, PageZoom.openingScale(fitScale = 1.5f, carried = 1.005f, mode = PageFit.WIDTH), 0.001f)
    }

    @Test
    fun `openingScale ignores a carried scale outside fit-to-width`() {
        assertEquals(1f, PageZoom.openingScale(fitScale = 1f, carried = 4f, mode = PageFit.SCREEN), 0.001f)
    }

    @Test
    fun `openingScale ignores a carried multiple at or below the fit`() {
        assertEquals(2f, PageZoom.openingScale(fitScale = 2f, carried = 1f, mode = PageFit.WIDTH), 0.001f)
        assertEquals(2f, PageZoom.openingScale(fitScale = 2f, carried = 0.5f, mode = PageFit.WIDTH), 0.001f)
    }

    @Test
    fun `carrying a pinch past fit-to-width magnifies the next page by it`() {
        // Fit-to-width on this letterboxed page is 2, so a 1.5 multiple opens it at 3.
        val carried = PageZoom.carrying(PageFit.WIDTH, letterboxed, carried = 1.5f, isRightToLeft = false)
        assertEquals(3f, carried.scale, 0.001f)
    }

    @Test
    fun `a carried pinch opens top-left in left-to-right`() {
        val carried = PageZoom.carrying(PageFit.WIDTH, letterboxed, carried = 1.5f, isRightToLeft = false)
        assertEquals(0f, carried.offset.x, 0.001f)
    }

    @Test
    fun `a carried pinch opens top-right in right-to-left`() {
        val carried = PageZoom.carrying(PageFit.WIDTH, letterboxed, carried = 1.5f, isRightToLeft = true)
        val slack = letterboxed.slack(3f)
        assertEquals(-slack.x, carried.offset.x, 0.001f)
    }

    @Test
    fun `nothing carried, or carried at the fit, opens at the ordinary fit-to-width`() {
        val fit = PageZoom.fitting(PageFit.WIDTH, letterboxed)
        assertEquals(fit, PageZoom.carrying(PageFit.WIDTH, letterboxed, null, isRightToLeft = false))
        assertEquals(fit, PageZoom.carrying(PageFit.WIDTH, letterboxed, 1f, isRightToLeft = false))
    }

    // D33 (task 8.16): who owns a finger in Curl, and where the turn starts from.

    @Test
    fun `a zoomed page pans whichever way the finger goes, so it does not turn`() {
        val zoomed = PageZoom(scale = 2f)
        assertTrue(zoomed.claimsPan(Offset(-40f, 0f), page))
        assertTrue(zoomed.claimsPan(Offset(0f, 40f), page))
    }

    @Test
    fun `a page at fit claims no pan, so a sideways finger turns it`() {
        assertFalse(PageZoom().claimsPan(Offset(-40f, 0f), page))
        assertFalse(PageZoom().claimsPan(Offset(0f, 40f), page))
    }

    @Test
    fun `fit-to-width scrolls a downward finger and leaves a sideways one to the turn`() {
        val width = PageZoom.fitting(PageFit.WIDTH, letterboxed)
        assertTrue(width.claimsPan(Offset(5f, 40f), letterboxed))
        assertFalse(width.claimsPan(Offset(-40f, 5f), letterboxed))
    }

    @Test
    fun `the frame a zoom draws in puts a fit-to-width page full across, at its top`() {
        val frame = PageZoom.fitting(PageFit.WIDTH, letterboxed).frame(letterboxed)
        // The page is fitted inside the frame, the way `ContentScale.Fit` fits it.
        val scale = minOf(frame.width / 500f, frame.height / 2000f)
        val left = frame.left + (frame.width - 500f * scale) / 2f
        val top = frame.top + (frame.height - 2000f * scale) / 2f
        assertEquals(screen.width.toFloat(), 500f * scale, 0.5f)
        assertEquals(0f, left, 0.5f)
        assertEquals(0f, top, 0.5f)
    }

    @Test
    fun `at fit the frame is the whole screen`() {
        val frame = PageZoom().frame(page)
        assertEquals(0f, frame.left, 0.001f)
        assertEquals(0f, frame.top, 0.001f)
        assertEquals(screen.width.toFloat(), frame.width, 0.001f)
        assertEquals(screen.height.toFloat(), frame.height, 0.001f)
    }

    @Test
    fun `every mode but fit-to-width ignores a carried scale`() {
        assertEquals(
            PageZoom.fitting(PageFit.SCREEN, letterboxed),
            PageZoom.carrying(PageFit.SCREEN, letterboxed, 5f, isRightToLeft = false),
        )
    }

    @Test
    fun `a panel is magnified to fill the screen and centred, within bounds`() {
        // Image 1000 x 1500 fits at 1: the page is 1000 wide and 1500 tall on a 1000 x 2000 screen.
        val tall = PageBounds.of(image = IntSize(1000, 1500), area = screen)
        val zoom = PageZoom.focusing(PanelRegion(0f, 0f, 0.5f, 0.5f), tall)
        // 500 x 750 into 1000 x 2000: width decides, so 2x.
        assertEquals(2f, zoom.scale, 0.001f)
        assertEquals(500f, zoom.offset.x, 0.001f)
        // Centring the panel would need 750, but the page only overhangs by 500: it stops at the top edge.
        assertEquals(500f, zoom.offset.y, 0.001f)
    }

    @Test
    fun `a panel that is the whole page is the fit`() {
        val zoom = PageZoom.focusing(PanelRegion(0f, 0f, 1f, 1f), page)
        assertEquals(PageZoom.FIT, zoom.scale, 0.001f)
        assertEquals(Offset.Zero, zoom.offset)
    }

    @Test
    fun `a tiny panel is held to the maximum zoom`() {
        val zoom = PageZoom.focusing(PanelRegion(0.4f, 0.4f, 0.41f, 0.41f), page)
        assertEquals(PageZoom.MAXIMUM, zoom.scale, 0.001f)
    }
}
