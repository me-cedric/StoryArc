# Design

## Android

- `AppSettings.eInkReading: Boolean = false`. Not in `SyncFields`: one screen, one device.
  Same shape as `useDynamicColor`, which is also Android-only.
- `TransitionChoices` gets `eInk: Boolean = false`.
  - `effective`: Slide when `eInk` and the choice is not a scroll. Scroll stays.
  - `unavailable`: with `eInk`, Curl, Slide and Fast fade carry `REDUCE_MOTION` as the reason.
    One reason, one string: the picker already says reduced motion removes animation. The
    stored `chosen` is untouched.
- Instant swap. Slide with animation off is already what the readers do where they do not
  animate:
  - comic: `Paging.goTo(animate = false)` for tap, key and button turns (`ReaderPager`).
  - EPUB: `goForward(animated = false)`, which `EpubPageTurns.turn` already uses for reduced
    motion. The `reduceMotion` lambda becomes `system || eInk`.
- Chrome fade: `AnimatedVisibility` in `ReaderPageSurface` and `EpubChrome` takes
  `EnterTransition.None` / `ExitTransition.None` when `LocalEInkReading` is true.
- Theme: `ReaderAppearance.linkedPreset` is `BOLD` when `eInkReading` is on. That path puts a
  theme in force without storing it (`followedAtOpen`), so turning the setting off restores
  the shelf's theme. No new theme.
- `LocalEInkReading` (design system, next to `LocalTapTurnsPages`): `MainActivity` provides it
  for the comic reader. `EpubReaderContent` provides it from `ReaderAppearance`.
- Settings row `reading_eink` in `ReadingGroup`, strings in four languages.

## Known limits

- A finger swipe in the comic `HorizontalPager` still settles with the pager's own short
  motion. A tap, key or volume turn is instant.
- Bold is near-black on near-white (OKLCH 12% / 99%), not `#000` on `#FFF`. Changing the
  token would change the theme for every reader.

## iOS

None. No iOS device has an e-ink screen.
