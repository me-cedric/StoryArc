## Context

`DownloadLibrary` (iOS) and `DownloadLibrary` (Android) already hold every record with
`state`, `expectedBytes` and `downloadedBytes`. Both queues already tell the platform when
the set of running downloads changes: iOS through `DownloadQueue.library` (observable),
Android through `DownloadService.follow`. Nothing aggregates bytes across the queue.

## Decisions

### One summary, same rule on both platforms

A download is *in the summary* when it is running, queued, or paused only because the
connection or the disk does not allow it (`waitingForWiFi`, `outOfSpace`). Paused by the
reader, failed and finished are not: the reader stopped them, or they need a tap in the app.
The summary holds:

- `titles`: how many downloads are in the summary.
- `fraction`: sum of `downloadedBytes` over sum of `expectedBytes`, for the downloads that
  state a size. `nil` when none does. A download with no stated size adds nothing to either
  sum, so the bar never claims a number it was not given.
- `waiting`: true when no download in the summary is running. The surface then reads
  "waiting" in grey (`secondary` colour on iOS, the default notification text on Android).

An empty summary (`titles == 0`) ends the surface.

### iOS

- `DownloadActivitySummary` in `StoryArcCore`, pure and host-tested, built from
  `DownloadLibrary`.
- `DownloadActivityAttributes` (ActivityKit) in `apps/ios/Widget/`, compiled into both the
  widget extension and the app by naming the one file in `project.yml`. Its `ContentState` is
  the summary. No static attributes.
- `DownloadActivityView` in the widget: lock screen and banner layout, and the four Dynamic
  Island regions. It shows a count and a `ProgressView(value:)`, or an indeterminate bar for
  a `nil` fraction. All colour is `.primary` or `.secondary`; no red, no tint for a wait.
- `DownloadActivityController` in the app target: observes `DownloadQueue.library` and calls
  `Activity.request` / `update` / `end(dismissalPolicy: .immediate)`. It acts only when the
  summary changed. It checks `ActivityAuthorizationInfo().areActivitiesEnabled` first and
  does nothing when the reader turned them off. Updates are local; `pushType` is `nil`.
- `NSSupportsLiveActivities` is `true` in the app's Info.plist (via `project.yml`).
- Strings go in the widget's `Localizable.xcstrings` in four languages.
- Request needs the app in the foreground. A download started in the foreground is the common
  case. One that is queued from a background wake-up gets no activity; it still runs.

### Android

- The progress percent, over the running and queued downloads, is computed in `DownloadQueue` from the same rule and sent to
  `DownloadService.follow(context, running, percent)`. `percent` is `-1` for unknown. The
  queue calls `follow` again only when the percent changes, so updates are at most 101.
- API 36 and later: `Notification.Builder` with `Notification.ProgressStyle`
  (`setStyledByProgress(true)`, one segment of 100, `setProgress(percent)` or
  `setProgressIndeterminate(true)`), and the `EXTRA_REQUEST_PROMOTED_ONGOING` extra (the
  `setRequestPromotedOngoing` setter is API 36.1). The manifest
  requests `POST_PROMOTED_NOTIFICATIONS`. The channel stays `IMPORTANCE_LOW`, which the
  promotion rules allow. The title stays the existing count plural. The system decides
  whether to promote; the notification is a valid ongoing notification either way.
- Below API 36: the present `NotificationCompat` builder, with `setProgress(100, percent,
  false)` in place of the endless bar when a percent is known.
- Android's `follow` is already called wherever the running count changes. A queue held for
  Wi-Fi has no running download, so the service stops: the foreground service ends with the
  work, as before. The "waiting" state is therefore an iOS-only rendering today.

### Privacy and product rules

No analytics, no push, no network call. Nothing red anywhere: the Android notification uses
no colour, the iOS view uses `.primary` and `.secondary`.

## Risks

- ActivityKit and promotion rules cannot be proved on a host. A device check is an open task.
- iOS cannot start an activity from the background, so a queue started there has none.
