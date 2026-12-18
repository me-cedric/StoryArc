# Design

## Detector

One pure function per platform, same algorithm and same cases. Android `PanelDetector`
(`core/model`), iOS `PanelDetector` (`StoryArcCore`).

Input: width, height, row-major 8-bit greyscale, and a reading direction. Output: a list of
integer rectangles `(left, top, right, bottom)` in the input's pixels, in reading order.
Bad input (a size under 8 or over 512, or a pixel count that is not width times height) gives
an empty list.

1. Border colour: the most common value of the outer one-pixel ring, taken in steps of 8
   grey levels. A pixel is background when it is within 24 levels of it.
2. A row or column of a region is a gutter line when at most 2 percent of its pixels in the
   region are not background.
3. Trim the gutter lines off the four sides of the region. An empty region is dropped.
4. XY cut: inside the trimmed region find the first run of at least 2 gutter lines between
   rows. If there is one, split there and recurse on both parts, top first. Otherwise do the
   same between columns, left first, or right first when reading right to left. Otherwise
   the region is a panel.
5. A panel under 8 percent of the width or of the height of the input is noise and is
   dropped. The walk stops at 32 panels.

Cost is a few passes over at most 512 by 512 bytes. The callers send at most 160 pixels on the
long side, so the cap is a guard and not a budget.

## Walk

`PanelWalk(count, index)` in the same two core modules. `count < 2` is inert: `next` and
`previous` return nothing and the caller turns the page. Otherwise `next` and `previous` move
`index` by one and return nothing at an end. `opening(count, forward)` starts at 0 when the
reader arrived forward and at the last panel when arriving back.

A `PanelRect` is the detected rectangle divided by the input size, so it is independent of
the page's pixels. The view turns it into a zoom.

## Android

- `AppSettings.panelByPanel: Boolean = false`. Not in a sync field: one device.
- `LocalPanelByPanel` in the design system, provided by `MainActivity`, as `LocalEInkReading`.
- `PanelReading` (feature/reader), remembered in `Pager`: the detected panels by page, the
  walk, and the direction of the last turn.
- `Pager.turn(target)` asks `PanelReading` first. It consumes a step that stays on the page.
  Otherwise it records the direction and turns as before.
- `ReaderPageSurface.SinglePage` runs detection for the page in front: the displayed bitmap is
  scaled to at most 160 pixels on its long side, copied to greyscale, and passed to the
  detector in `Dispatchers.Default` under `withTimeoutOrNull(1500)`. Any exception gives no
  panels. The work itself is bounded by the 160 pixel copy, not by the timeout, which a
  blocking pass cannot be cut short by.
- `PageZoom.focusing(rect, page)` gives the zoom that fits the panel inside the viewport.
  `ZoomablePage` takes `panelFocus: PanelRect?` and moves its zoom there: instant under
  reduced motion or e-ink, an animation of 250 ms otherwise. A null focus returns to the fit.
- Panel view is inert when the effective mode is Curl or a scroll mode, when two pages share
  the screen, or when the publication has a PDF text layer.
- Setting row `reading_panel_by_panel` in `ReadingGroup`, strings in four languages.

## iOS

- `AppSettings.panelByPanel: Bool = false`, decoded as false when absent. Not in
  `SyncFields`.
- Environment value `panelByPanel`, set in `StoryArcApp` as `turnPagesByTappingTheEdges` is.
- `PanelWalkState` in `ReaderView` (one `@State`, so the file stays under the cap) holds the
  panels of the page in front and the walk.
- `turn(by:)` asks the walk first, as Android's `turn` does. Curl turns reach `turn(by:)` after
  the curl, so Curl stays whole through the mode rule above.
- Detection: `PanelBitmap.regions(of:rightToLeft:)` draws the `CGImage` into an 8-bit gray
  `CGContext` of at most 160 pixels on the long side. It runs in a detached task. The 160
  pixel copy bounds the work.
- `ScrollingPage` takes `panelFocus: CGRect?` (normalised). When it changes the coordinator
  calls `zoom(to:animated:)` on the rectangle mapped into the fitted image, or sets the fit
  scale when it becomes nil. `animated` is false under Reduce Motion.

## Known limits

- Gutters that a balloon or a bleed crosses are not found, so the neighbours merge into one
  panel. The page then shows that merged panel, which is never worse than the whole page.
- A page with a tinted or textured margin finds fewer panels.
- A swipe over a magnified panel pans it. It does not turn the page.
