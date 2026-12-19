# Tasks

Test first. A tick means the code exists and a check asserts it. It does not mean anyone
watched it work on a device or against a real WebDAV server.

## 1. Android

- [x] 1.1 `WebDavTest` (`core/catalogue`): address rules, the Basic rule, the multistatus parse (DOCTYPE, external entity, entry cap, depth cap, foreign and non-child hrefs), and the client against an in-process server (method, `Depth`, credential, 401, 404, not 207, redirect, size cap, chunked, unreachable).
- [x] 1.2 `WebDavAddress.kt`, `WebDavListing.kt`, `WebDavClient.kt` in `core/catalogue`.
- [x] 1.3 `WebDavSourceTest` (`feature/library`): an `http(s)` locator is WebDAV and never SMB, the walk, the probe states.
- [x] 1.4 `WebDavSource.kt` (`WebDavPage`, `WebDavSourceState`); `SmbContributor` takes the file address from a closure; `ServerLibrary`, `SourceHealth` and `SmbContinuedRead` ask for a WebDAV page first; `SmbLocator.parse` refuses an `http` locator.
- [x] 1.5 `WebDavConnection` and `WebDavSheet`; the share sheet links to it; `AppSheet.AddWebDav`; the re-enter-password sheet picks it by locator.
- [x] 1.6 Four-language strings for the sheet and the source detail sentence; `WebDavTransportNoteTest`.
- [x] 1.7 `Catalogue30AddWebDavSheetTest`: the sheet in light, dark and at the largest text size, drawn through `WebDavForm` (the sheet's content, split from the connection so a snapshot can draw it). Catalogue entry 30.
- [x] 1.8 `WebDavBrowserScreen`, reached from the source tap (`Screen.WebDav`); `WebDavSourceTest` asserts the rows.
- [~] 1.9 Device check on API 36 against `scripts/webdav-server.mjs` and a Nextcloud: add, read, stream, download, offline grey, rejected password.
  Seen (2026-12-19, API 36 emulator, `scripts/webdav-server.mjs` on 4450): add `10.0.2.2/dav` (10 titles in the library), read a title from Library and Search, open `narrated.epub`, and `Download it` (detail then says `On this device, readable with no network`). Not seen: stream, offline grey, a rejected password, a Nextcloud server. The folder-by-folder browser was not reached from the UI: a WebDAV source with ten items is not partial and no row opened it.
- [x] 1.10 `WebDavTrustTest`: a self-signed server over TLS, driven end to end. The untrusted certificate is refused before any request or password reaches the server, the pinned one lists, a pin for another certificate does not. Seen to fail when the trust check was removed. The same file asserts that `HttpURLConnection` refuses `PROPFIND`, which is why the client is a socket client.
- [x] 1.11 `WebDavTest`: a redirect whose `Location` is not a URI (a space, a brace) is `NotWebDav`, never an exception. Seen to fail before the fix.

## 2. iOS

- [x] 2.1 `WebDavTests` (`CatalogueTests`): the same cases as 1.1, through a `URLProtocol` stub.
- [x] 2.2 `WebDavAddress.swift`, `WebDavListing.swift`, `WebDavClient.swift` in `Catalogue`.
- [x] 2.3 `WebDavSourceTests` (`LibraryFeatureTests`): locator split, walk, probe states.
- [x] 2.4 `WebDavSource.swift` and the dispatch in the library read, the health probe and the continuation.
- [x] 2.5 `WebDavConnection` and `WebDavSheet`, four-language strings, and the routes from `SmbSheet`, `AddingSources` and `SourceReconnectSheet`. `WebDavConnectionTests` asserts the connection.
- [x] 2.5b Snapshot of `WebDavSheet`, entry 30 (`SourceSheetCatalogueTests`), looked at in light, dark and largest. The address prompt was drawn as a blue link and read as a typed value: fixed.
- [x] 2.6 `WebDavBrowserView`, reached from `SourceBrowser` for a WebDAV source; `WebDavBrowsingTests` asserts the rows. Not the SMB view: that one is welded to `SmbClient`, `SmbLocator` and the SMB fetch and offer flow. A PDF is taken from its library page, as every `https` row is.
- [ ] 2.7 Simulator check against `scripts/webdav-server.mjs`.

## 3. Fixture and release notes

- [x] 3.1 `scripts/webdav-server.mjs` on port 4450, with a `--self-test` that was seen to fail when the range answer was broken, and its row in the port table of `AGENTS.md` section 7.
- [x] 3.2 One line in `RELEASE_NOTES.md` under `## Unreleased`, four languages, under Phones and tablets: "Add a WebDAV folder." The Play text measured with `playNotes` is en-US 412, de-DE 454, es-ES 437, fr-FR 494. fr-FR has 6 characters left, so another line in that section needs a trim first.
