## Why

A download of a four-hundred-megabyte comic outlasts the time a reader keeps the app on
screen. Today the reader must open the app to see how far it got. Both platforms have a
system place for exactly this: the iOS Live Activity (lock screen and Dynamic Island) and
the Android Live Update, a promoted ongoing notification with a progress bar. The Android
download notification today shows only a count and an endless bar.

## What Changes

- **Both platforms: the download queue's progress shows outside the app.** One surface for
  the whole queue: how many titles are in flight and how far the bytes have come.
- **iOS: a Live Activity** on the lock screen and in the Dynamic Island. It starts when the
  queue takes work, updates as bytes arrive, and ends when the queue is empty.
- **Android: a Live Update** on API 36 and later, a promoted ongoing notification with a
  progress bar. Below API 36 the present ongoing notification stays, now with a real bar
  when the sizes are known.
- A source that cannot be reached is shown in grey. Nothing is red, and nothing is sent
  anywhere.

## Capabilities

### Modified Capabilities

- `offline-downloads`: a new requirement, progress outside the app.

## Platforms

Both. iOS and Android each state their own surface in `design.md`.

## Non-goals

- Push-updated activities. No server, no push token, no analytics (`AGENTS.md` §2).
- Per-title controls on the activity. Pause and cancel stay in the downloads view.
- A progress surface for anything other than the download queue.
- A Windows, macOS or Linux surface.

## Impact

- iOS: the widget extension gains an activity; the app gains a small controller that follows
  the queue; `NSSupportsLiveActivities` is set in the app's Info.plist.
- Android: `DownloadService` builds the notification; the manifest gains
  `POST_PROMOTED_NOTIFICATIONS`.
- A reader who turned Live Activities or notifications off sees nothing new, and the
  downloads still run.
