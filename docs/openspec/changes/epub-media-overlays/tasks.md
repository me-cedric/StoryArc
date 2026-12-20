# Tasks

A tick means the code exists and a host test or a compile asserts it. It does not mean anyone
heard it. Observations stay unticked until somebody has run them on a simulator, an emulator or
a device.

## 1. The shared rules

- [x] 1.1 Fixtures: `narrated.epub` and `overlay-hostile.epub` from `scripts/generate.py`, with
      `expectedOverlayPassages` in the manifest. Run `pnpm fixtures:build`.
- [x] 1.2 iOS: `MediaOverlayParser` and `MediaOverlayTrack` in `StoryArcCore`, with
      `MediaOverlayTests`. Check: `swift test --filter MediaOverlay` in `apps/ios/Packages/StoryArcKit`.
- [x] 1.3 Android: the same two types in `core/model`, with `MediaOverlayTest`, case for case.
      Check: `pnpm gradle :core:model:testDebugUnitTest --tests '*MediaOverlayTest'`.
- [x] 1.4 Both: `EpubReader` detects a SMIL entry, builds the track and copies audio out of the
      container, asserted against the manifest. Checks: `EpubMediaOverlayTests` (iOS) and
      `EpubMediaOverlayTest` (Android).

## 2. Playing it

- [x] 2.1 iOS: `OverlaySource` beside `SpokenSource`, behind `SpokenVoiceSource`, started by
      `startReadAloud` and drawn by `ReadAloudCentre`. Check: `pnpm build:ios`.
- [x] 2.2 Android: `NarrationController` as a second `SpokenVoice`, started through
      `ReadAloudHost.beginNarration`. Check: `pnpm gradle :feature:epubreader:compileDebugKotlin`.
- [x] 2.3 Both: the menu offers the narration first and the synthetic voice as a second row.
      Four languages on each platform. Android check: `ReadAloudRowTest`. iOS check:
      `pnpm strings:ios` and `pnpm build:ios`.

## 3. Checks that need a device

- [x] 3.1 iOS: `pnpm test:ios:epub` on a booted simulator, to run the package tests with the new
      sources compiled in.
  Done 2026-12-19: `pnpm test:ios:epub` passed on a booted simulator.
- [ ] 3.2 iOS: a test for `OverlaySource` over a `Publication` opened from `narrated.epub`: it
      reports the three passages in order and crosses the chapter. Needs a simulator because
      Readium is iOS-only.
- [~] 3.3 iOS: open `narrated.epub`, start narration, watch the highlight and the page follow,
      skip, change speed, pause. Light and dark. The snapshot of the reader menu with the two
      rows is recorded with `pnpm snap:ios:record` once a simulator is booted.
  Seen (2026-12-19, iPhone 17 Pro simulator, iOS 27.0): the menu offers the narration first, it starts, and the page follows from Chapter 1 into Chapter 2. Not seen: the highlight (the clips last under a second), skip, speed, pause, dark.
- [~] 3.4 Android: on the API 36 emulator, open `narrated.epub` and do the same. Confirm the
      shade and the lock screen show the one media notification, and that closing the reader
      leaves the narration playing.
    Seen (2026-12-19, API 36 emulator, `narrated.epub` first streamed from WebDAV, then on the device): the menu offers the narration, it starts, the page moves from Chapter 1 into Chapter 2, the passage on screen is shaded grey while it plays, and the controls show previous, pause, next and stop. Media3 has one session in state `PLAYING` with title `narrated`, and one notification in `dumpsys notification` (id 1001, category `transport`, actions 3).
  Seen again (2026-12-19, API 36 emulator, local `narrated-long.epub`, clips 6 s): pause switches the session to `PAUSED` and play back to `PLAYING`; next sentence moves to Chapter 2 with `Passage s3.`; stop sets the session to `NONE` and hides the controls. The notification shade shows one media card (`Narrated / StoryArc Fixtures`, pause and previous/next) and the lock screen shows the same card. Closing the reader during playback leaves the session `PLAYING` and the detail screen shows the mini player (`Narrated / Chapter 1 / Pause`). Not seen: speed change, and iOS.
- [~] 3.5 Both: with the network off, narration plays. With a proxy that logs requests, none is made while it plays.
  Seen (2026-12-19, API 36 emulator, local `narrated-long.epub`, airplane mode on): the reader opens and the narration state is `PLAYING`. Not seen: a proxy request log, and iOS.
- [ ] 3.6 Android: record a menu snapshot with `pnpm snap:android:record` if the menu is added to
      the catalogue; today `ReadAloudRowTest` is the check of the two rows.

## 4. Release notes

- [x] 4.1 `RELEASE_NOTES.md`: not added. The German and French Play text would pass 500
      characters with the line (501 and 508). Shorten another line, then add one line in
      each of the four languages.
  Done: the unreleased notes were regrouped and carry the narration line in four languages.
