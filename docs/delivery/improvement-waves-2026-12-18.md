# Improvement waves, 2026-12-18

The owner asked for a list of improvements on 2026-12-18, then asked to plan and build all of
them. This page is the record to resume from. The integration branch is
`feature/elastic-noyce-f8cf5e`. Nothing is pushed or merged to `main` without the owner's request.

## Rules for each wave

- Three subagents at most at one time.
- Each change has its own OpenSpec change under `docs/openspec/changes/`, written before code.
- Each worker has its own worktree and first runs `git merge --ff-only feature/elastic-noyce-f8cf5e`.
- A worker runs host tests and builds only. It starts no emulator and no simulator.
- The parent session rebases each branch onto the integration branch, runs the gates again, and
  runs one review at the end of the wave.

## Checked against the source, and dropped

| Option | Result |
| --- | --- |
| Search inside a book | Built on both platforms (`SearchInBook`, `PdfTextSearch`). |
| Android 17 local network permission | Handled (`LocalNetworkPermission.kt`, API 37 gate, denied text). |
| Widget and notification memory limits | Handled. The widget is Glance and the cover is capped at 480 px. |
| Drag to reorder | Built for lists on iOS (`onMove` in `ShelfDetail.swift`). Grid reorder is not planned. |
| Android Handoff API | Not planned. A cross-device continue needs a shared account or a server. |
| `toolbarMinimizeBehavior` | Not planned. The tab bar already minimises on scroll. |

## Waves

| Wave | Change | Scope | State |
| --- | --- | --- | --- |
| 1 | `lock-screen-download-progress` | iOS Live Activity and Android Live Update for the download queue | built, device checks open |
| 1 | `ios-app-actions` | App Intents and App Shortcuts on iOS, equal to the Android actions | built, device checks open |
| 1 | `private-trust-and-large-screens` | Private CA trust for Kavita; the reader orientation lock on large screens under API 37 | built, device checks open |
| 2 | `look-up-and-translate` | Look up and translate a text selection, with system sheets | built, device checks open |
| 2 | `reading-statistics` | Time read, books finished and streak, on the device only | built, device checks open |
| 2 | `e-ink-reading-mode` | No animation, high contrast, for e-ink Android devices | built, device checks open |
| 3 | `koreader-progress-sync` | Progress sync through a KOReader sync server | built, device checks open |
| 3 | `webdav-source` | WebDAV as a source kind | built, device checks open |
| 3 | `opds-page-streaming` | Read a comic from an OPDS-PSE catalogue with no full download | built, device checks open |
| 4 | `komga-server` | Komga as a first-class source | built, device checks open |
| 4 | `audiobookshelf-server` | Audiobookshelf as a source | built, device checks open |
| 4 | `epub-media-overlays` | Text highlighted in step with narration | built, device checks open |
| 5 | `story-so-far` | On-device recap after a long gap (iOS Foundation Models) | built, device checks open |
| 5 | `panel-by-panel-view` | On-device panel detection in the comic reader | built, device checks open |
| 5 | `watch-remote` | Apple Watch and Wear OS playback remote | built, device checks open |

Two options have no wave yet, because each needs an owner decision first: sync between two
devices on a LAN (needs a discovery and pairing design, and a change to ADR-0006), and a
television client (a new platform under ADR-0001).

## Device check, 2026-12-19

Run on an iPhone 17 Pro simulator (iOS 27.0) and on an API 36 emulator, against the mock
servers on ports 4444, 4445, 4450, 5001, 5002, 5003 and 5004 (Kavita on 5001 because macOS
takes 5000). No real device and no real server was used.
Each change's `tasks.md` carries a dated note of what was seen and what was not.

Seen to work on iOS: KOReader sync (pull on open, push on a page turn), Komga and
Audiobookshelf (add, titles in the library, keep, read or listen, restart, progress write for
Komga), Look up, Translate, reading statistics, EPUB narration with the page following, the
four App Shortcuts. `pnpm test:ios:epub` and `pnpm snap:ios` pass.

Seen to work on Android: Komga (add, titles in the library, keep, read, progress write on the
back gesture), Audiobookshelf (add, titles in the library, keep, listen, restart, resume,
progress write), WebDAV (add, titles in the library, read a title, open an EPUB, download it),
KOReader sync for a book on the device (pull on open, push on open and a page turn), Look up
and Translate (both open the system handler), narration (starts, the page follows from
Chapter 1 into Chapter 2, the passage is shaded, one media notification and a playing
session), the Reading settings for e-ink (black on white, Bold theme) and panels (a page with
no panels stays whole and a tap turns one page), reading statistics, the rotation lock in the
comic reader (the window stays at 1080x2400 while the device rotates), a rotation of the EPUB
reader (it reflows and keeps the place), and the add sheets opened expanded.
`connectedDebugAndroidTest` passes.

Also seen on Android in a second pass on 2026-12-19: OPDS page streaming (`Panel Stream`,
`Page 1 of 3` to `Page 3 of 3`, with `/pse/comic/0..2` requested), a PDF streamed from WebDAV
and read with the selection bar, a rejected WebDAV password in the add sheet, the WebDAV source
reading `Not answering` in grey with the downloaded copy still readable, the KOReader Turn off
confirmation (Cancel leaves the account), the PDF Look up and Translate bar (both open the
Google handler), narration with the longer fixture (pause, next, stop, the shade, the lock
screen, closing the reader, airplane mode), an ongoing ProgressStyle notification for a slow
download (indeterminate, because the mock entry states no size), panel-by-panel on real panels
including an RTL page, and a WebDAV row that offers Download and is catalogued with its pages,
direction, digest and cover.

Defects that only the running app showed, all fixed on this branch:

- Every add sheet opened from iOS Settings was black with a black title in the light
  appearance. Older than this branch.
- A Komga or Audiobookshelf server could be added, and then no path on a phone reached its
  books, on both apps.
- A kept server book did not read as on the device, then lost that state at a restart (iOS).
- No position reached Komga for a book opened from the library (iOS), and no position reached
  any server when the Android reader closed with the back gesture. The second one is older
  than this branch and covered Kavita too.
- A series page opened under the shelf of its source (iOS). Older than this branch.
- On Android every add sheet opened at half height and hid the result of Connect below the
  fold. It now opens with its result and action in view.
- A WebDAV shelf row was not treated as a share: its long-press menu had no Download, a
  downloaded copy could not pair with it, and `ShareCatalogue` did not read its pages,
  direction or cover. Fixed on both platforms; `ShareReadTest`/`ShareReadTests`,
  `ShareCatalogueTest`/`ShareCatalogueTests` and `LibraryMergeTests` cover it.
- A kept publication from a share drew two rows, the share row and the local copy. Fixed
  in `DownloadFold` on both platforms; `DownloadFoldTest` and `DownloadFoldTests` cover it.
- The Android PDF selection bar put eleven controls in one row and clipped Search, Look up,
  Translate and Deselect off-screen. It is now two rows, like iOS's `PdfSelectionMenu`.
- `Turn off` for KOReader sync deleted the key without asking on both platforms; it now asks
  first. Seen on Android; on iOS the dialog title first showed the raw key
  `kosync.remove.confirm`, fixed to read the feature's string table, and the simulator then
  showed the localized title.
- No source detail offered a way into a source's own browser, so a saved OPDS navigation
  root (0 titles) and a WebDAV folder could not be browsed from Settings on either platform.
  Each source whose kind has its own browser now has a Browse row above Test connection;
  seen on both platforms on 2026-12-20 with an OPDS source saved at `/opds`: Browse closes
  Settings, selects the Library tab and opens the catalogue browser. Snapshot entries 11 and
  24 on iOS and `11-source-detail` on Android were re-recorded and viewed.
- The first Browse after launch on iOS landed on `Not answering`, because a library health
  probe cancelled by the tab transition was recorded as unreachable. `probeNetworkSources`
  now ignores a cancelled probe; `SourceRetryWiringTests` asserts the guard. Seen on the
  iPhone 17 Pro simulator: Browse on the WebDAV source opens its folder browser on the first
  tap.
- A saved OPDS feed that is a navigation root drew no "More from this library" footer
  because its slice looked complete. A navigation root now reports that it holds more, so the
  footer appears on both platforms; the seeded `/opds` source reads `At least 0 titles` and
  `More from Attic Catalogue`. `OpdsContinuedReadTests` and `OpdsContinuedReadTest` assert the
  slice.

Also seen on 2026-12-20: on the iPhone 17 Pro simulator (iOS 27.0) and the API 36 emulator, a
seeded OPDS source saved at `/opds` (0 titles) reached its catalogue browser through
Settings → Your libraries → Attic Catalogue → Browse. Settings closed, the Library tab was
selected, and the browser showed `All publications, 11 titles`, `Series, 2 titles` and
`Members only`. The `Retry` seen below the sections on Android was the failed-download
reminder for an earlier download named `unreadable`, not part of the catalogue page.

Also seen on 2026-12-20: the WebDAV folder browser on both platforms against
`scripts/webdav-server.mjs` on 4450 with a folder and files. Android: added
`http://10.0.2.2:4450/dav` through the WebDAV sheet, then Browse on its source detail opened
the folder browser showing `Series`, `single-page.cbz` and `text-pages.pdf`; `Series` showed
`natural-sort.cbz`, which opened at `Page 1 of 12`. iOS: Browse on `Server Rack` opened the
same rows; `single-page.cbz` opened at `Page 1 of 1`. Against a local Nextcloud 35 server on
port 4460, both apps added the WebDAV folder with `ada` / `lovelace`, listed its rows
(`Documents`, `Photos`, `Series`, `Templates`, the PDFs, `single-page.cbz` and `text-pages.pdf`),
and opened `Series` → `natural-sort.cbz` at `Page 1 of 12` (2026-12-20).

Also seen on 2026-12-20: KOReader progress sync on the iPhone 17 Pro simulator against a real
`koreader/kosync` server in Docker on port 5003. Test connection accepted the account; a page
turn in `Fine Print` wrote progress `2` at 50% to the server, and setting the server to progress
`3` at 100% moved the book to `Page 3 of 3` when it reopened.

Also seen on iOS in the simulator on 2026-12-19: WebDAV add (`Server Rack`, 11 titles); OPDS
page streaming from the `--pse` route (`Page 1 of 3` to `Page 3 of 3`, with `/pse/comic/0..2`
requested) through the remote search row; the PDF selection menu's Look up and Translate, which
open the system dictionary sheet (`No Content Found`) and the Apple translation consent sheet;
anchored Turn off confirmation with the localized title, outside tap leaving the account and
confirm removing it; and the Dynamic Island compact Live Activity indicator during the slow
download, gone when the queue ended.

Not checked: the Live Activity lock screen, a system-promoted Live Update chip and a sized
download whose bar moves; panel-by-panel on iOS, Reduce Motion and an e-ink device; Siri and
Spotlight; the recap (needs Apple Intelligence); both watches; the reader orientation lock on
an API 37 tablet; and on Android the system handler behind its Google consent page and
narration speed change. On iOS: a title downloaded from WebDAV, the lock-screen Live
Activity, a dictionary entry on the simulator, and a real device. On Android: a real KOReader
sync server.

Open observations: the new Browse row in source detail opens its catalogue browser directly
on both platforms. On WebDAV a source with ten items is not partial; its folder browser is
reachable from the Browse row in source detail and was seen on a simulator and an emulator
against the mock WebDAV server and a local Nextcloud 35 server on 2026-12-20. The stale
duplicate row for `narrated.epub` from an older cache was still visible, but the second pass
did not reproduce it for a new WebDAV download.

Owner decisions that the check raised: the system Translate sheet sends the text to Apple
unless offline translation is on, while the Privacy screen says data leaves only to the
reader's libraries; the KOReader "Turn off" confirmation is now added on both platforms;
one "More from" row for each server stays at the foot of the Library tab on iOS.
