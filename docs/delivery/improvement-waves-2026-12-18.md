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

Not checked: the Live Activity and the Live Update (the mock download is 1 kB and finishes at
once), panel-by-panel reading on a real comic, OPDS page streaming (the mock has no route),
Siri and Spotlight, the recap (needs Apple Intelligence), both watches, an e-ink device, the
reader orientation lock on an API 37 tablet, and on Android: the PDF Look up and Translate
bar, the system handler behind its Google consent page, WebDAV stream, offline grey, a
rejected password and a Nextcloud, KOReader sync against a real server and for a book not on
the device, and narration seen past the fixture's 1.5 seconds (pause, skip, speed, the shade
and lock screen, and closing the reader while it plays).

An open observation from the walk, not investigated: after `Download it` on `narrated.epub`
from WebDAV and an app restart, Library and Search show two rows for the same file, `narrated`
(`From 10.0.2.2/dav`) and `Narrated` (`On this device`).

Owner decisions that the check raised: the system Translate sheet sends the text to Apple
unless offline translation is on, while the Privacy screen says data leaves only to the
reader's libraries; "Turn off" for KOReader sync deletes the key with no confirmation; one
"More from" row for each server stays at the foot of the Library tab on iOS.
