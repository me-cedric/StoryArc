# Tasks

Test first. A tick means the code exists and a check asserts it. It does not mean anyone
watched it work on a device.

## 1. Model (Android)

- [x] 1.1 `EInkChoicesTest`: with `eInk`, Slide, Curl and Fast fade run as Slide; a scroll choice stays; the three rows are unavailable; `chosen` is unchanged. `core/model`.
- [x] 1.2 `TransitionChoices(eInk)` and `AppSettings.eInkReading` (default off, an old stored file reads off). `core/model`.

## 2. Readers (Android)

- [x] 2.1 `ReaderAppearanceTest`: `eInkReading` gives linked preset Bold, and the stored theme is not asked to change. `feature/epubreader`.
- [x] 2.2 `ReaderAppearance`, `LocalEInkReading`, EPUB turn and chrome wiring.
- [x] 2.3 Comic `ReaderPager` and `ReaderViewModel.transitions` wiring; chrome fade.

## 3. Settings

- [x] 3.1 Reading row and strings in `values`, `values-de`, `values-es`, `values-fr`.
- [x] 3.2 `RELEASE_NOTES.md` line in four languages.

## 4. Close

- [ ] 4.1 Device check on an e-ink Android device: taps turn with no animation, chrome appears with no fade, EPUB is black on white.
  Seen (2026-12-19, API 36 emulator, not an e-ink device): the E-ink screen switch turns on, the launcher resolves to `MainActivityInk`, and an EPUB opens black on white with the Bold theme. Still open: an e-ink device, and the animation and fade judged by eye.
- [x] 4.2 No catalogue entry draws the Reading group (09 draws the Settings root), so no snapshot changes. `pnpm test:android` passes.
