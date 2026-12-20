## 1. Summary rule (iOS)

- [x] 1.1 Test first: `DownloadActivitySummaryTests` in `StoryArcCoreTests`: empty library, one running with size, two with one unsized, reader-paused and failed left out, waiting-for-Wi-Fi counted and `waiting` true. `pnpm test:ios:host`
- [x] 1.2 `DownloadActivitySummary` in `StoryArcCore`. `pnpm test:ios:host`

## 2. Live Activity (iOS)

- [x] 2.1 `DownloadActivityAttributes` and `DownloadActivityView` in `apps/ios/Widget`, wired in the widget bundle; the attributes file also built into the app by `project.yml`; `NSSupportsLiveActivities` set. `pnpm build:ios`
- [x] 2.2 `DownloadActivityController` in `apps/ios/App`, started from `StoryArcApp`. `pnpm build:ios`
- [x] 2.3 Widget strings in en, de, es, fr. `pnpm build:ios`
- [x] 2.4 `pnpm lint:ios`

## 3. Live Update (Android)

- [x] 3.1 Test first: percent rule in `DownloadProgressTest`; service test at API 34 (progress bar); Robolectric 4.16 has no API 36 image, so the Live Update branch is task 4.4. `pnpm gradle :feature:library:testDebugUnitTest`
- [x] 3.2 `DownloadService` builds the notification per API level; manifest permission; `DownloadQueue` passes the percent. `pnpm gradle :feature:library:lint :feature:library:testDebugUnitTest`

## 4. Close

- [x] 4.1 Reader line in `RELEASE_NOTES.md`, four languages, Play text within 500 characters
- [x] 4.2 `pnpm spec:validate && pnpm spec:guard && pnpm lint`
- [x] 4.3 Device check, iOS simulator: start a download, see the Dynamic Island, and see it end with the queue.
  Seen (2026-12-19, iPhone 17 Pro simulator, iOS 27.0, `scripts/opds-server.mjs --pse` on 4444, `Slow Transfer` with `?slow=45`): after Download, leaving the app to the home screen showed the compact Dynamic Island indicator with a downward arrow and a progress ring while the 45-second transfer ran, and it was gone after the queue finished.
- [ ] 4.3a Device check, iOS: lock the phone and see the activity on the lock screen; needs a physical device or a simulator with the lock control.
- [~] 4.4 Device check, Android API 36: the notification is promoted and the bar moves. Needs an emulator; not run here.
  Seen (2026-12-19, API 36 emulator, `scripts/opds-server.mjs --pse` on 4444, OPDS entry `Slow Transfer` with `?slow=45`): tapping Read starts an ongoing notification with `android.title=Downloading 1 title`, `android.template=android.app.Notification$ProgressStyle`, `android.progressIndeterminate=true` and `android.requestPromotedOngoing=true`. The feed gives that entry no size, so the bar is indeterminate. Not seen: a sized download whose bar moves, and a system-promoted Live Update chip.
