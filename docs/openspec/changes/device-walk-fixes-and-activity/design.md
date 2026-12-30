# Design: device-walk fixes and a global activity indicator

Evidence below was read in the source on 2026-12-30. "Observed" means the file was read.
"Assumed" means it was not run or not verified, and a task names how to prove it.

## Context

The owner met five problems on a production build (see `proposal.md`). Four are defects. The
fifth, the activity indicator, is a missing feature. The defects share a theme: the app does work
that the reader cannot see, and it reports a failure with one sentence for every cause.

## Decisions

### D1. One activity model, one place that records jobs

**Observed.** Android has `SyncStatus` (`LibrarySyncRunner.kt:15`), `LibraryNotice` and the
"still being read" count (`SourceRefresh.kt`, `StillBeingRead.kt`), and the download queue's
`library: StateFlow<DownloadLibrary>` (`DownloadQueue.kt:148`). iOS has the twins plus
`DownloadActivityController.swift`. Each draws on one screen. Nothing joins them.

**Decision.** Add one small model per platform, `ActivityJobs`, in the library feature module
(Android `feature/library`, iOS `StoryArcKit/LibraryFeature`). It holds a list of `ActivityJob`
values: `id`, `kind` (`sourceRead`, `librarySync`, `openFetch`, `downloads`, `pendingPositions`),
`title`, `step`, `progress` (`indeterminate`, `fraction`, or `count of total`), and `state`
(`running`, `waiting`, `failed`, `done`). It is a plain value type with a pure ranking function
(D2), so a JVM test and a host Swift test can assert it without a screen.

The model does not own the work. Each existing runner reports into it through one narrow call
(`start`, `update`, `finish`, `fail`). Where a runner already has a state flow, a thin adapter
maps it, so no runner changes its own logic. This keeps the existing `LibraryNotice` strip: it
stays as the Library tab's local line, and the indicator is the cross-page one. The two never
draw for the same job on the same page: while the Library tab is in front and its strip is
drawn, the indicator omits the source-read row it duplicates. Assumed: the strip is the
smaller change to keep than to remove. Task 1.4 proves the two do not double up.

### D2. Ranking and the line

Pure function `lead(jobs)`: a failed job that needs attention first only if no job is running;
otherwise `openFetch`, `sourceRead`, `librarySync`, `downloads`, `pendingPositions`. The line
reads `<title> — <step>` and adds `· N more` when others run. A fraction renders as a percentage,
a count as `3 of 12`, an indeterminate job as the step alone. A waiting job reads grey.

### D3. Where the indicator sits

**Android.** Material 3: a compact bar item is not a navigation destination, so it is not added
to the navigation bar (that would break `navigation-shell`: four destinations, none added
by configuration). It is an action in the top app bar of Home, Library and Downloads, drawn as a
small circular progress icon with the count, and a thin linear progress line under the bar when
one job has a fraction. Tapping it opens a modal bottom sheet with the job list. On a window with
a sidebar the same action sits in the top bar of the pane. Assumed: `ModalBottomSheet` from
material3 1.5.0 alpha (already pinned, see `AGENTS.md` §7). The sheet's rows are `ListItem`s.

**iOS.** The Tab bar has a bottom accessory slot on iOS 26: `tabViewBottomAccessory`
(`TabView` modifier). Assumed: it is available at the floor of iOS 26.0 and draws a glass
capsule above the tab bar that minimises with it. The indicator is that accessory, drawn only
while jobs exist, and tapping it presents a sheet with the list. Task 1.6 checks the symbol and
its behaviour in the installed SDK before use. If it is not there at 26.0, the fallback is a
toolbar item in each of the three screens, which matches Android.

*Checked 2026-12-30 against the iPhoneOS 27.3 SDK.* `tabViewBottomAccessory` exists from iOS 26.0
(`isEnabled:` from 26.1), so the floor allows it. It is not used: `AppShell` already gives the one
slot to the player's `PlayerDock`, and a second accessory would take that slot from the transport
(`PlayerCentre.isRunning` enables it). The fallback is built: a trailing `.primaryAction` toolbar
item on Home and the shelf (`ActivityToolbarItem`), present only while a job exists, opening a
sheet with the list. The shelf's on-device and search faces share the shelf's toolbar. Behaviour
on a device is not yet checked.

**Both.** The element is one control with a text alternative that names the lead job and step,
marked as a polite live region on Android and `accessibilityLabel`/`accessibilityValue` on iOS.
It is at least 48 dp and 44 pt. No colour carries the meaning alone: a failure also has an icon
and the word.

### D4. A saved source starts a visible, retried read

**Observed.** On Android the add sheets call `host.library.addSource(it)` then
`host.library.readServers(pins)` once (`AppSheets.kt:62`). `ServerLibrary.read` runs a source
inside `runCatching { … }.getOrNull()` (`ServerLibrary.kt:68`) and a failure becomes an empty
slice: nothing is reported, the source keeps reading `connecting`, and no one retries until
`SourceRetryTriggers` fires on a connectivity change or a foreground return. A reader who
saves a server on a working connection that stalls once has no further trigger. The Kavita read
is also sequential: one request for the page, then two per series, for up to 60 series
(`KavitaContributor.kt:102`).

**Decision.**
1. `readServers` reports through `ActivityJobs`: `start` per source, an `update` per series
   with `count of total` (the page already knows `series.size`), `finish` or `fail`.
2. `ServerLibrary.read` returns a per-source outcome (`read`, `empty`, `failed(reason)`) instead
   of dropping a throw. A `failed` outcome sets the source `Unreachable(now)` only for a network
   cause, and registers the source with the existing retry loop (`retryUnreachableSources`,
   `SourceRetry.kt`). iOS `LibrarySourceHealth` is the twin.
3. The series loop in `KavitaContributor.page` fetches a series' volumes and status with a
   bound of 4 concurrent series (Android `Semaphore`, iOS a `TaskGroup` of width 4).
   Assumed: 4 is safe for a home server. A task measures the first read of the mock server at
   widths 1 and 4 before the number is kept. Failed series stay in `KavitaFailedSeriesStore`
   as today, and the row's Try again calls `KavitaContributor.retry` for them.
4. Rows are published as they arrive: `readServers` adopts after each series batch, not only at the end,
   so titles appear while the read runs. Observed: `readServers` adopts only after `ServerLibrary.read` returns
   (`LibraryViewModel.kt:370`); the change moves it inside the page loop in slices of 10 series.

### D5. Server shelves reach Home through the read, not through Home

**Observed.** `RememberedShelf` is written only by the Shelves screen
(`ShelvesScreen.kt`, `saveRememberedShelves`), and Home reads it through
`HomeShelfIndex.assemble(... remembered ...)` (`HomeDestination.kt:182-200`). `home-screen`
forbids Home from reaching a source, which is a rule this change keeps.

**Decision.** `ServerLibrary.read` for a Kavita source also asks `client.collections()` and
`client.readingLists()` (two small requests, after the series page). Their result is written with
the existing `HomeShelfIndex.remembering(found, previous)` and `saveRememberedShelves`. The rule
from the Shelves screen is copied, not re-invented: replace, not merge, and skip the write when
the server did not answer. The Shelves screen keeps its own fetch, which still drives creation
and editing. iOS: `LibraryModel` read path, `HomeShelfListing`, `ShelvesView`.

Entry points. Android: on a window without a sidebar, Library gets Shelves as a visible
choice. Observed: the sidebar already carries it (`AppShell.kt:384`) and the phone has only the
`⋮` menu (`LibraryTopBar.kt:131`). Assumed: a `SecondaryTabRow` with `Library | Shelves` inside the
Library destination, the Material 3 pattern for two peers under one destination. The overflow
item stays for one release and is removed in the next, so a reader who learned it is not stranded.
iOS: a segmented picker in the Library navigation bar (`Picker` with `.segmented`), the same two
peers. Home: each shelf heading is a `NavigationLink` / clickable row into `Shelves` at the
kind. Observed: `onShowAllShelves` exists (`HomeDestination.kt:305`); the change extends it to
carry the kind.

### D6. Opening a reading-list entry

**Observed.**
- Android `fetchEntry` (`KavitaShelfScreens.kt:575`) calls `client.chapter(id)`, which reads the
  whole body into a `ByteArray` with no cap (`KavitaClient.kt:551`, `limit = Int.MAX_VALUE`),
  writes it, and returns `NotSent` for every Throwable. The release build has
  `isMinifyEnabled = true` and no `largeHeap` (`app/build.gradle.kts:51`, manifest read).
- The queue route streams to disk: `DownloadQueue.fetchChapter` (`DownloadQueueKavita.kt:68`).
- iOS `KavitaEntryOpening.attempt` is the mirror and names its cache file
  `"<series> <chapterId>"` (`KavitaEntryOpening.swift:35`), while the chapter list names it
  `"<series> <chapter.number>"` (`KavitaChapterList.swift:289`). The publication id is
  path-first, so one chapter gets two ids and two origins.
- Assumed, not proven: an out-of-memory error is the cause of the report. Task 3.1 reproduces it
  with a mock server that serves a 150 MB CBZ on an emulator with the release heap before any
  fix is judged, and records the actual exception.

**Decision.**
1. Both platforms fetch a list entry through one streaming helper that writes the body to a
   `.part` file beside the cache and renames it when whole: `streamChapter` (Android,
   `EntryFailure.kt`) and `fetchKavitaChapter` (iOS, `KavitaCacheFile.swift`), which call the new
   `KavitaClient.chapterToFile`. Changed on 2026-12-30 from "through the download queue": the
   queue route records a kept download and a row in the downloads list, which is not what a
   chapter opened once is (`kavita-server` and `offline-downloads` are different promises). A
   chapter already in the cache opens without a request. The queue-backed transfer row waits
   for the activity model (group 1), which reads this helper's progress. A chapter kept by the
   queue is not yet looked up here (task 3.3 stays partial).
2. `EntryOpening.NotSent` becomes a closed set: `unreachable`, `refused` (401/403),
   `notFound` (404), `outOfSpace`, `outOfMemory`, `interrupted`, `unreadable`. A function maps
   the thrown error to one of them; the string resources get one sentence each, in four
   languages (`values`, `-de`, `-es`, `-fr`; the iOS string table).
3. One chapter is one path on both platforms. Android's two routes already share
   `kavitaCacheFile(context, chapterId, mediaType)`. iOS keeps its per-chapter directory
   (`Kavita/<chapterId>/`) and both routes now ask `kavitaCachedChapter(chapterId:)` first, so
   whichever route wrote the file first named it and the other opens that file. Changed on
   2026-12-30 from "rename to `<chapterId>.<ext>` with a launch migration": a rename moves
   a file that a stored position and publication id already name, and reuse by directory moves
   nothing. A body that does not index is deleted, or the cache would hand it back for ever.
4. A missing `libraryId` or `volumeId` (value 0) in a list item is resolved from
   `KavitaProgressStore.catalog` or one `Series/volumes` request before the origin is stored.
   Assumed (reported by a read of `KavitaClient.kt:150`, not run): Kavita refuses a progress report against library 0. Task 3.5 checks it against the mock.

Consequence for accessibility: the failure sentence is an alert with the reason as text and a
Try again button, announced by TalkBack and VoiceOver.

### D7. iOS folder pick

**Observed.** `pickingLocalLibrary` (`LibraryImportAction.swift:75-98`) derives the route from
`pick.wrappedValue` inside `onCompletion`. The `isPresented` binding's setter clears `pick`
when the sheet closes, and the comment claims `onCompletion` runs first. A `.nil` falls to
`importFile`, which rejects a directory with "Cannot open this file" (string key
`library.import.failed.title`).
Assumed: the order differs on a device. Task 4.1 writes a host test of the pure routing
function first (a directory URL with `pick == nil` must route to `addFolder`) and a simulator UI
test that picks an "On My iPhone" folder.

**Decision.**
1. Route by what was picked: `url.hasDirectoryPath` (or `resourceValues(.isDirectoryKey)`),
   with `asked` only as a hint. A pure function `route(asked:isDirectory:)` returns `folder` or
   `file`, and a directory is never `file`.
2. `addFolder` returns a result. A failure sets a folder-specific alert with its own strings
   (`library.folder.failed.title`, a body that names the folder), instead of discarding the
   result with `try?` (`LibraryModel.swift:313`).
3. Provider items. **Observed:** the scanner uses `contentsOfDirectory` with `.skipsHiddenFiles`
   (`LibraryScanner+Listing.swift:36`) and no coordination. **Decision:** list with
   `FileManager` including hidden `.name.icloud` placeholders, map each to its real name, mark it
   `notDownloaded`, and on open call `startDownloadingUbiquitousItem(at:)` then read through
   `NSFileCoordinator`. Assumed: these APIs behave the same on every Files provider; only
   iCloud Drive is verified, and a task tests it on a device with iCloud Drive. Other providers
   either materialise on `NSFileCoordinator` read or fail with a named error.

Android's SAF folder is not changed: Observed in the report that it works, and a provider
placeholder is handled by the provider on `openInputStream`.

### D8. Android source detail

**Observed.** `SourceDetailScreen.kt` draws centred `TextButton`s (snapshot `11-source-detail`).
**Decision.** One `Card` containing `ListItem` rows (Browse with a chevron, Test connection,
Refresh, Free up space), then a second card with the Remove row in the error colour that opens
an `AlertDialog`. This mirrors iOS's grouped list (snapshot `24-source-detail-one-of-one-title`)
and Material 3's list pattern, and fixes the "related actions stacked" fault of `AGENTS.md` §6.
No action changes its behaviour.

## Risks and trade-offs

- Four concurrent series requests could trip a small server's rate limit. Mitigation: width is
  one constant, measured in task 2.4, and a 429 lowers it to 1 for that source.
- Publishing titles in slices changes the order in which rows arrive. The shelf's order is by
  its own sort, so the reader sees growth and no reordering. Task 2.6 asserts it.
- `tabViewBottomAccessory` is new. The fallback in D3 costs one more composable per screen.
- Renaming iOS cached chapter files can orphan an open reading position. The migration keeps the
  old file until the new one has the same publication id, and tests that.
- `ActivityJobs` is a new global. It holds no secrets and no URLs with keys: a job title is a
  source name or a publication title, never an address. Redaction is asserted by a test.

## Migration

None for data. The iOS cache rename (D6.3) runs once at launch and is idempotent.

## Open Questions

- Does the owner want the activity list to keep finished jobs for the session? Assumed no: a
  finished job leaves the list, except a failure, which stays until the reader dismisses it or
  the job succeeds.
- Should Desktop clients get the indicator? Deferred: they are base only (ADR-0018).
