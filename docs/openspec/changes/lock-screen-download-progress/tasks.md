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
- [ ] 4.3 Device check, iOS: start a download, lock the phone, see the activity and the Dynamic Island; it ends with the queue. Needs a device or simulator; not run here
- [ ] 4.4 Device check, Android API 36: the notification is promoted and the bar moves. Needs an emulator; not run here
