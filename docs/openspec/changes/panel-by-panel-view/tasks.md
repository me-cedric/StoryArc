# Tasks

Test first. A tick means the code exists and a check asserts it. It does not mean anyone
watched it work on a device.

## 1. Detector and walk

- [ ] 1.1 `PanelDetectorTest` (Android, `core/model`) and `PanelDetectorTests` (iOS, `StoryArcCoreTests`), case for case: 2 by 2 grid, full-page splash, wide panel over two narrow ones, no gutters, right-to-left page, bad input.
- [ ] 1.2 `PanelDetector` on both platforms.
- [ ] 1.3 `PanelWalkTest` and `PanelWalkTests`: inert under two panels, forward, back, opening forward and back.
- [ ] 1.4 `PanelWalk` on both platforms.

## 2. Setting

- [ ] 2.1 `AppSettings.panelByPanel`, default off, an older stored file reads off. A test on each platform.
- [ ] 2.2 Settings row and strings in four languages, on each platform.

## 3. Android view

- [ ] 3.1 `PageZoomTest`: `focusing` fits a panel inside the viewport, centred, bounded.
- [ ] 3.2 `PageZoom.focusing`, `PanelReading`, `ZoomablePage.panelFocus`, `Pager.turn` wiring, bitmap to greyscale.
- [ ] 3.3 Snapshot of the Settings Reading group if a catalogue entry draws it.

## 4. iOS view

- [ ] 4.1 `PanelFocusTests`: the rectangle mapped into the fitted image.
- [ ] 4.2 `PanelBitmap`, `ScrollingPage.panelFocus`, `turn(by:)` wiring, environment value.

## 5. Close

- [ ] 5.1 `RELEASE_NOTES.md` line in four languages, if the Play text stays under 500 characters.
- [ ] 5.2 Device check on a phone, both platforms: a real comic page steps through its panels in order, an RTL manga page steps right to left, Reduce Motion and e-ink change panels with no animation.
- [ ] 5.3 iOS snapshot of the Settings Reading row, on a simulator.
- [ ] 5.4 All checks of the wave pass.
