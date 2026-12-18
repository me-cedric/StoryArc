# Panel-by-panel view

## Why

On a phone a full comic page is too small to read without constant zoom. A guided view moves
through the panels in reading order, each as large as the screen allows. Other readers sell
this. The cost is the detection, and the detection can be classic image processing: the
gutters between panels are rows and columns near the page border colour.

Checked in the source first (`rtk proxy grep -rn`, both apps): no panel detection, panel
setting or panel focus exists on either platform. The pieces that exist and are reused:

- `PageZoom` (Android) and the `UIScrollView` zoom (iOS) already magnify and pan a page.
- The page turn paths (`turn` on Android, `turn(by:)` on iOS) already serve a tap, a key, a
  volume button, a controller and the screen reader actions.
- The page bitmap is already decoded under the decoder limits. The detector reads a small
  copy of it and decodes nothing.
- `LocalEInkReading` (Android) and Reduce Motion (both) already say when a move is instant.

## What changes

- One setting, "Panel by panel", off by default, in Settings under Reading, on both platforms.
  Device-local and not synced.
- On: a comic page with two or more detected panels opens on its first panel in reading
  order, magnified to fill the screen. A forward turn moves to the next panel, then to the
  next page. A backward turn moves to the previous panel, then to the last panel of the
  previous page.
- The move between panels is an animated zoom and pan, or an instant change when reduced
  motion or the Android e-ink setting is on.
- Detection is a pure function from a small greyscale bitmap to panel rectangles, written
  once per platform with the same cases. It runs off the main thread, with a time limit.
- One panel found, none found or a failure: the page shows whole, as today.

## Non-goals

- A machine learning model, Vision, ML Kit, a new dependency or any network use.
- Panel view in Curl, in the scroll modes, over a two-page spread, or on a PDF. Those show
  the page whole.
- Turning a page by swipe while a panel is magnified. A swipe pans the magnified panel, as
  zoom does today. A tap zone, a key, a volume button and the screen reader actions step.
- Detecting speech balloons, reading order inside a panel or non-rectangular panels.
- Syncing the setting.

## Capabilities

Modified: `comic-reader`.
