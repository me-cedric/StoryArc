# Tasks

A tick means the code exists and a check passes. It does not mean anyone watched it on a
watch.

## 1. iOS: publish the full set

- [x] 1.1 Test first: `apps/ios/Packages/StoryArcKit/Tests/PlaybackTests/NowPlayingFieldsTests.swift`.
  A narrated source gives title, detail, elapsed, total, rate and default rate. A voice gives
  no total. Paused gives rate 0 and keeps the default rate. Run `pnpm test:ios:host`.
- [x] 1.2 Add `NowPlayingFields` in `NowPlaying.swift`, outside the `#if os(iOS)`.
- [x] 1.3 `NowPlaying.publish()` maps the fields, adds the default rate and the media type
  `.audio`. Run `pnpm build:ios`.

## 2. Android: no code change

- [x] 2.1 Checked in the source: title, author, cover, duration, position, speed, seek
  commands at 15 s and 30 s, and open skip commands. Existing tests: `ControllerAccessTest`,
  `VoicePlayerTest`, `SkipButtonsTest`.

## 3. Open: needs a device

- [ ] 3.1 Apple Watch: play a narrated book at 1.5x, pause from the Now Playing app, check
  the title, the time left, skip 15 and 30, and the speed.
- [ ] 3.2 Apple Watch: read aloud shows title, cover, play, pause, sentence skip, no scrubber.
- [ ] 3.3 Wear OS (API 36 phone image or a real watch): the media controls show title, cover,
  progress, play, pause and previous or next. Note whether they show the two skip buttons.
  If they show none for a narrated book, reopen the watch-app decision.
- [ ] 3.4 Both: ending the session withdraws the controls.

## 4. If the owner decides for a watch app

Not started. Do not add a target before the owner decides.

- [ ] 4.1 ADR: the channel (WatchConnectivity, Wearable Data Layer) and whether audio plays
  on the watch. Standalone playback needs downloads on the watch.
- [ ] 4.2 watchOS: a SwiftUI target in `project.yml` with a sleep timer and a chapter list.
- [ ] 4.3 Wear OS: a Compose for Wear OS module with the same two controls.
