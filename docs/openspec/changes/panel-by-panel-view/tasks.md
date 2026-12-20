# Tasks

Test first. A tick means the code exists and a check asserts it. It does not mean anyone
watched it work on a device.

## 1. Detector and walk

- [x] 1.1 `PanelDetectorTest` (Android, `core/model`) and `PanelDetectorTests` (iOS, `StoryArcCoreTests`), case for case: 2 by 2 grid, full-page splash, wide panel over two narrow ones, no gutters, right-to-left page, bad input.
- [x] 1.2 `PanelDetector` on both platforms.
- [x] 1.3 `PanelWalkTest` and `PanelWalkTests`: inert under two panels, forward, back, opening forward and back.
- [x] 1.4 `PanelWalk` on both platforms.

## 2. Setting

- [x] 2.1 `AppSettings.panelByPanel`, default off, an older stored file reads off. A test on each platform.
- [x] 2.2 Settings row and strings in four languages, on each platform.

## 3. Android view

- [x] 3.1 `PageZoomTest`: `focusing` fits a panel inside the viewport, centred, bounded.
- [x] 3.2 `PageZoom.focusing`, `PanelReading`, `ZoomablePage.panelFocus`, `Pager.turn` wiring, bitmap to greyscale.
- [x] 3.3 No catalogue entry draws the Reading group (as for `e-ink-reading-mode`), so no Android snapshot changes. The panel focus itself is a zoom of a page the existing snapshots already draw; a snapshot of a focused panel is not added.

## 4. iOS view

- [x] 4.1 `PanelFocusTests`: the rectangle mapped into the fitted image.
- [x] 4.2 `PanelBitmap`, `ScrollingPage.panelFocus`, `turn(by:)` wiring, environment value.

## 5. Close

- [x] 5.1 `RELEASE_NOTES.md` line in four languages, if the Play text stays under 500 characters.
- [~] 5.2 Device check on a phone, both platforms: a real comic page steps through its panels in order, an RTL manga page steps right to left, Reduce Motion and e-ink change panels with no animation.
  Seen (2026-12-19, API 36 emulator, e-ink on): the Panel by panel switch turns on; with it on, a comic page with no panels stays whole and a tap turns one page (`Page 1 of 3` to `Page 2 of 3`) with no animation. Seen with real panels: a left-to-right page steps 40 -> 90 -> 140 -> 190, and the RTL WebDAV manga `Panel Manga #1` steps 90 (top right) -> 40 (top left) -> 190 (bottom right) -> 140 (bottom left), read from the pixel centre of each focused panel, then the next page. Not seen: iOS, Reduce Motion, and a real e-ink device.
- [x] 5.3 iOS snapshot of the Settings Reading group with the *Panel by panel* row, entry 35 (`FeatureScreenCatalogueTests`), looked at in light, dark and largest. No fault.
- [ ] 5.4 iOS snapshot of a focused panel, on a simulator. Open: `ReaderView` loads its pages through the reader model, and no fixture page with detected panels is wired into a snapshot. Needs a fixture page and a seam in `ReaderPanels`.
- [ ] 5.5 The wave's checks pass on the merged result.
