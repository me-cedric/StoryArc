# Tasks

Test first. A tick means the code exists and a check asserts it. It does not mean anyone
watched it work on a device or against a real Komga server.

## 1. The change

- [x] 1.1 Proposal, spec delta for the new capability `komga-server`, design.

## 2. Client and wire types

### Android (`core:komga`, `core:catalogue`)

- [x] 2.1 `RawHttpTest` (`core:catalogue`): method, headers, body, sized and chunked answers, a redirect is returned and not followed, a body over the cap is refused, a header with a line break is refused. The pinned self-signed server is asserted through `KomgaTrustTest` (2.7).
- [x] 2.2 `RawHttp.kt` in `core:catalogue`.
- [x] 2.3 `KomgaTest`: address rules, the clear-text rule, every route and verb, the header, paging, the decode of recorded JSON, 401 and 403, redirect, oversize, unreachable.
- [x] 2.4 `KomgaAddress.kt`, `KomgaClient.kt`, `KomgaModels.kt`; module `core:komga` in `settings.gradle.kts`.

### iOS (`Komga` target)

- [x] 2.5 `KomgaClientTests`: the same cases as 2.3, through a `URLProtocol` stub. Its decode cases cover the models, as `KomgaTest` does on Android.
- [x] 2.6 `KomgaAddress.swift`, `KomgaClient.swift`, `KomgaModels.swift`; target `Komga` in `Package.swift`.
- [x] 2.7 Untrusted certificate refused before any request, on both platforms (`KomgaTrustTest`, `KomgaTrustTests`).

## 3. Add a server and browse

- [x] 3.1 `SourceKind.komgaServer` and every exhaustive `switch` and `when` on both platforms.
- [x] 3.2 Add sheet with address, API key or user name and password; the secret goes to the secure store.
- [x] 3.3 Libraries and series browser with paging; grey when unreachable.
- [x] 3.4 Snapshot of the add sheet in light and dark. Android recorded and looked at (`Catalogue31AddKomgaSheetTest`). iOS: entry 31 (`SourceSheetCatalogueTests`), looked at in light, dark and largest. The large title was cut to "Komga serv..." at the largest size: now an inline title.
- [x] 3.5 Four-language strings on both platforms.

## 4. Read a book

- [x] 4.1 Series detail with books and the Continue action.
- [x] 4.2 Open and keep a book through the download queue, with `authorization()`.

## 5. Progress

- [x] 5.1 `KomgaProgressStore` and the queued push; the pull on refresh; mark read and unread.

## 6. Read lists and collections

- [x] 6.1 Read lists and collections screens with the 404 sentence.

## 7. Fixture and release notes

- [x] 7.1 `scripts/komga-server.mjs` on port 5003, with a `--self-test` (seen to fail when the progress write was broken), and its row in `AGENTS.md` section 7.
- [x] 7.2 One line in `RELEASE_NOTES.md` under `## Unreleased`, four languages, when the add flow works for a reader.
- [ ] 7.3 Device check on API 36 and on a simulator against the mock and a real Komga.

## 8. Titles in the library

- [x] 8.1 A Komga series and book become library rows by the rule of a Kavita series, bounded to the first 30 series. `ServerBookContributorTests`, `ServerBookContributorTest`.
- [x] 8.2 A kept or opened row goes through the download queue, on both platforms.
- [x] 8.3 The search offer names a Komga source, so its browser opens from a scoped search. `ServerSearchOfferTests`, `ServerSearchOfferTest`.
- [~] 8.4 Device check: add a Komga source and see its titles in the library, then keep one.
  Seen on iOS (2026-12-19, iPhone 17 Pro simulator, iOS 27.0, mock on port 5003): add the server from Settings, its titles in the library and in Search, keep a book, Read, the page restored after a restart, one PATCH read-progress on close. Open: Android, a real Komga.
  Seen on Android (2026-12-19, API 36 emulator, mock on port 5003): add the server, its series in the library and on Home, Download it on the page of a book, Read, the comic reader, no Downloading row after the keep, one PATCH read-progress when the reader closes with the back gesture. Not seen: a restart, a failed keep, a real Komga.
- [x] 8.5 A kept Komga book is the row it came from: its download record folds into the `book:<id>` row, the keep adopts it at once, and a launch adopts it again: iOS reads the servers and then folds the downloads in (`refreshOnLaunch`); Android folds them in beside the server read, and either order converges. `ServerBookKeepTests`, `ServerBookKeepTest`, `DownloadFoldTest`.
- [x] 8.6 A keep that fails leaves a failed record in the queue, so the reader sees the reason. `ServerBookKeepTests`, `ServerBookKeepTest`.
- [x] 8.7 iOS: a series opened from a source shelf opens on top of it. The source screen is a page on the stack path, not an item destination. Not unit-testable: check on a simulator.
- [x] 8.8 A book opened from the library reports and takes its progress as one opened from the browser does. The note of a kept book is filed under the kept file's id, so the row, which has the server's id, is found by its server identifier. The open pulls the server position first, and a close is held until that pull was answered (`KomgaSession`). `KomgaSessionTests`, `KomgaSessionTest`.
- [x] 8.9 Android: the page of a `book:` row offers Download as a Kavita chapter's page does, keeps it, then offers Read. A keep that fails shows the queue's sentence on the page. `ServerBookKeepTest`, `DetailNeedsCopyTest`, catalogue entries 5e and 5f.
- [x] 8.10 Android: the result of Connect is in view in the add sheets (Komga, Audiobookshelf, Kavita, WebDAV, SMB, online library). `SheetScrollTest`. Seen on the API 36 emulator (2026-12-19), all six sheets: the sheet opens expanded (`rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))`), and after Connect the result and the action are in view with no scroll. Komga: "Signed in as ada@example.com" and Add. Audiobookshelf: "Signed in as ada" and Add. Kavita: "Signed in as ada" and Add. WebDAV: "Connected to 10.0.2.2/dav" and Add. SMB: the folder list and "Read from this folder". Online library: "Connected to All publications" and Add. Not seen: a smaller screen or the largest text size.
- [~] 8.11 Android: closing the reader with the system back gesture reports the position, and a finished keep draws no "Downloading" row. Back pops the screen without the reader's close action, so the report hangs on the screen leaving (`ReaderLeavesReportWiringTest`, `DetailFinishedKeepTest`). Open: seen on the emulator.
