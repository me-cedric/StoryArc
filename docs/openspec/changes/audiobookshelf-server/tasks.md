# Tasks

A tick means the code exists and a check asserts it. It does not mean anyone watched it work
on a device.

## 1. Plan

- [x] 1.1 Proposal, spec delta, design, tasks. `pnpm spec:validate && pnpm spec:guard`.

## 2. Client, both platforms, test first

- [x] 2.1 Android `core:audiobookshelf`: address rule, wire types, client (login, libraries,
      items, item, cover, file request, progress get and put), typed errors. Tests against
      recorded JSON and a local HTTP server: `pnpm gradle :core:audiobookshelf:testDebugUnitTest`.
- [x] 2.2 iOS `Audiobookshelf` target: the same, `pnpm test:ios:host`.
- [x] 2.3 Pure position mapping and merge, both platforms, asserted case for case.
- [x] 2.4 Account store: token in the secure store, address and user in preferences. Both platforms.
- [x] 2.5 Trust tests: pin installed before connect, redirect not followed, clear text to a
      public host refused, body capped. Android has all four, with a real TLS handshake
      (`AudiobookshelfTrustTest`). iOS tests the last three; the pin is `OpdsTrustDelegate`, which
      the kosync tests already drive, and a TLS handshake needs a simulator-free server that did
      not exist for iOS yet. 6.5 added it: `AudiobookshelfTrustTests`.

## 3. Add a server and browse

- [x] 3.1 Add-server form on both platforms. Android has the snapshot test (catalogue entry 32,
      light, dark and largest). iOS has none yet: needs a simulator, see 6.3.
- [ ] 3.2 Library list and book list screens, grey when unreachable. Built on both platforms
      (`AudiobookshelfBrowserScreen`, `AudiobookshelfBrowserView`); the grey state is the source
      health probe. No screen test asserts them yet: see 6.7.
- [ ] 3.3 Book detail with files and chapters. Built on both platforms; the detail shows title,
      author, narrator and length and one action. The file and chapter list is not drawn. See 6.7.

## 4. Play a book

- [x] 4.1 Download the files of a book through the existing download path, token in a header.
      Android: `AudiobookshelfOpeningTest` (folder, part names, hard-linked files read by
      `AudiobookFolder`). iOS: `AudiobookshelfOpeningTests`. The queue transfer itself is not run.
- [x] 4.2 Open the downloaded book in the existing player, with the server chapters. Android:
      `AudiobookshelfBookTest` and `OpenedAudiobook`. iOS: `ServerLayoutTests` (the reader takes the
      chapters and the part titles from the origin note).

## 5. Progress

- [x] 5.1 Push on save and pull on open for a downloaded book, using the mapping of 2.3.
      Pure rules asserted on both platforms: `settle`, the push gate, the 4 second timeout.
      Android reports only for a book opened from the Audiobookshelf browser. iOS reports for any
      book whose folder holds the origin note.
- [x] 5.2 Grey status row in Settings, as for kosync. The source rows already show the probe
      state, and `syncsReadingProgress` is true for the kind on both platforms
      (`ProgressCapabilityTests`, `ProgressCapabilityTest`).

## 6. Checks that need a device or a server

- [x] 6.1 Mock server `scripts/audiobookshelf-server.mjs` on port 5004, row in AGENTS.md section 7.
      `node scripts/audiobookshelf-server.mjs --self-test` passes, and fails by name when the
      newer-record rule, the token check or the password check is removed.
- [ ] 6.2 Run against a real Audiobookshelf server: login, browse, download, play, progress.
- [x] 6.3 iOS snapshot of the add-server sheet, entry 32 (`SourceSheetCatalogueTests`), looked at in light, dark and largest. The large title was cut at the largest size: now an inline title.
- [x] 6.5 iOS pin test against a self-signed server (`AudiobookshelfTrustTests`). It proves that
      the per-task delegate forwards the challenge to `OpdsTrustDelegate`: with the forwarding
      replaced by default handling, all three cases fail. The server helper is a copy of the one
      in `KomgaTrustTests`; two test targets cannot share a file without a third target.
- [x] 6.4 `RELEASE_NOTES.md`: Audiobookshelf is in the "New sources" line, four languages.
- [ ] 6.6 Run the mock (`node scripts/audiobookshelf-server.mjs packages/test-fixtures`) with an
      Android emulator and an iOS simulator: add, browse, download, play, close, reopen.
- [ ] 6.7 Snapshot tests for the library list, book list and book detail, on both platforms. iOS: open. `AudiobookshelfBrowserView`, `AudiobookshelfBookList` and `AudiobookshelfBookDetail` load through `AudiobookshelfClient` into private `@State`, so a fixture needs a seam first (an injected loader).
- [ ] 6.8 Remove `AudiobookshelfAccountStore` on both platforms: the single-account flow of
      section 2.4 is replaced by the Source kind and nothing calls it.
- [x] 6.9 iOS: a downloaded Audiobookshelf book is not in the library after a relaunch (its folder
      has no download record, so the scan skips it); opening it again from the browser finds the
      folder and does not download again. Removing the source deletes its book folders
      (`AudiobookshelfOpeningTests`); Android does the same (`SourceActionsTest`).
- [ ] 6.10 Android: reporting works only for a book opened from the browser; the car and the
      resumption paths play a server book without its chapters.

## 7. Review fixes

- [x] 7.1 A start position is not pushed over a finished book. Both platforms:
      `AudiobookshelfBookTests`, `AudiobookshelfBookTest`.
- [x] 7.2 iOS: a failed pull is unanswered. `AudiobookshelfClientTests`; Android already
      was, now asserted in `AudiobookshelfClientTest`.
- [x] 7.3 iOS: the push gate of a book closes when an open begins. `AudiobookshelfBookTests`.
- [x] 7.4 Android: removing a source drops its session entries. `AudiobookshelfOpeningTest`.
      iOS looks the account up in the registry at each save.
- [x] 7.5 Removing a source deletes its Audiobookshelf book folders on both platforms.
- [x] 7.6 Android: the queue records go after linking, and a failed fetch deletes its folder.
      Not asserted: `fetch` needs a live queue and server.

## 8. Titles in the library

- [x] 8.1 An Audiobookshelf book becomes a library row, bounded to the first 50 books. `ServerBookContributorTests`, `ServerBookContributorTest`.
- [x] 8.2 A kept or opened row goes through the download queue and the gathered folder, on both platforms.
- [x] 8.3 The search offer names an Audiobookshelf source, so its browser opens from a scoped search. `ServerSearchOfferTests`, `ServerSearchOfferTest`.
- [x] 8.4 Android: a kept book that the library opens pulls the server position first and reports under the same gate as one opened from the browser (`AudiobookshelfSession.openedKept`). `AudiobookshelfKeptOpenTest`. iOS reads the origin from the folder, so it needed no step.
- [~] 8.5 Device check: add an Audiobookshelf source and see its books in the library, then keep one.
  Seen on iOS (2026-12-19, iPhone 17 Pro simulator, iOS 27.0, mock on port 5004): add the server from Settings, its books in the library, keep one, Listen, the chapter title from the server in the mini player. Not seen: a progress write (the mock prints no request), a restart. Open: Android, a real server.
- [x] 8.6 A kept book is adopted into its `abs:<id>` row at once, so the page offers it. `ServerBookKeepTests`, `ServerBookKeepTest`. Android: the folder is outside the download store, so the row is openable but not marked as kept (follow-up).
- [x] 8.7 A keep that fails leaves a failed record in the queue, so the reader sees the reason. `ServerBookKeepTests`, `ServerBookKeepTest`.
- [x] 8.8 iOS: a series opened from a source shelf opens on top of it. See `komga-server` 8.7.
- [x] 8.9 A launch gives a kept folder to its `abs:<id>` row by the origin note in the folder, so the row is on this device after a restart. The folder has no download record, so the download walk cannot find it. `ServerBookKeepTests`, `ServerBookKeepTest`.
- [x] 8.10 Android: the page of an `abs:` row offers Download as a Kavita chapter's page does, keeps it, then offers Listen. A keep that fails shows the queue's sentence on the page. `ServerBookKeepTest`, `DetailNeedsCopyTest`, catalogue entries 5e and 5f.
- [x] 8.11 Android: the result of Connect is in view in the add sheets. See `komga-server` 8.10. Seen on the API 36 emulator (2026-12-19): after Connect the Audiobookshelf sheet shows "Signed in as ada" and Add with no scroll.
- [~] 8.12 Android: a finished keep draws no "Downloading" row on the page of an `abs:` row (`DetailFinishedKeepTest`). The player saves on every tick, so the back gesture needed no change. Open: seen on the emulator.
