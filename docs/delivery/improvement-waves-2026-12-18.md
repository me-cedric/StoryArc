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
| 4 | `audiobookshelf-server` | Audiobookshelf as a source | part built, completion running |
| 4 | `epub-media-overlays` | Text highlighted in step with narration | built, device checks open |
| 5 | `story-so-far` | On-device recap after a long gap (iOS Foundation Models) | built, device checks open |
| 5 | `panel-by-panel-view` | On-device panel detection in the comic reader | built, device checks open |
| 5 | `watch-remote` | Apple Watch and Wear OS playback remote | built, device checks open |

Two options have no wave yet, because each needs an owner decision first: sync between two
devices on a LAN (needs a discovery and pairing design, and a change to ADR-0006), and a
television client (a new platform under ADR-0001).
