# Tasks

A tick means the code exists and a host check asserts it. It does not mean anyone saw it on a device.

## 1. Pure parts, both platforms, case for case

- [x] 1.1 Test first: `KosyncDocumentIDTests.swift` and `KosyncDocumentIdTest.kt` (empty file, short file, offsets, known digest).
- [x] 1.2 `KosyncDocumentID` on both platforms.
- [x] 1.3 Test first: `KosyncProgressTests.swift` and `KosyncProgressTest.kt` (page, EPUB, clamp, percentage fallback, merge outcomes).
- [x] 1.4 `KosyncProgress` on both platforms.
- [x] 1.5 Test first: `KosyncRequestTests.swift` and `KosyncRequestTest.kt` (headers, key hash, body, answer parsing).
- [x] 1.6 `KosyncRequest` and `KosyncClient` on both platforms.

## 2. Account storage

- [x] 2.1 `KosyncAccount` on both platforms: address and user name plain, key in `CredentialStore`.

## 3. Wiring and screen

- [x] 3.1 Settings rows: address, user name, password, test button. Strings in four languages. Both platforms.
- [x] 3.2 Pull when a book opens and push on save, EPUB, PDF and page-based comics. Both platforms, for a file on the device. The decision is host-tested (`KosyncSyncTest`, `KosyncSyncTests`); no reader was run.
- [x] 3.3 Grey state for an unreachable server. Android snapshot `kosync-rows-unreachable`; the sentence table is tested on both platforms.
- [x] 3.4 Snapshot tests of the new rows: Android (`Catalogue12KosyncRowsTest`, form and unreachable, light, dark and largest).
- [x] 3.4a iOS snapshots of `KosyncSettingsSection`, entries 33a (no account) and 33b (account, server did not answer), looked at in light, dark and largest. *Turn off* is now in the destructive style.
- [x] 3.4b iOS: confirm before *Turn off*. It deletes the stored key at once and the reader must type the password again; a confirmation dialog is not built.
  Built on both platforms: Turn off opens a dialog (`Turn off KOReader sync?` / `The saved key is deleted. To sync again, type the password again.`) with Cancel and destructive Turn off. `KosyncSettingsSectionTests.turnOffAsksFirst` reads the iOS source to assert the confirmation. Seen on Android (2026-12-19, API 36 emulator): the dialog shows and Cancel leaves the account in place. Seen on iOS (2026-12-19, iPhone 17 Pro simulator, iOS 27.0): the system renders the dialog as an anchored popover with the localized title `Turn off KOReader sync?`, the message and a destructive `Turn off`; tapping outside dismisses it and leaves the account in place, and confirming removes the account and shows the empty form. The iOS dialog title showed the raw key `kosync.remove.confirm` before the fix; `Text("kosync.remove.confirm", bundle: .module)` now reads the table.
- [x] 3.5 `scripts/kosync-server.mjs` on port 5002, row in AGENTS.md section 7. Self-test in `pnpm lint`. Client tests: `KosyncClientTest` (local server) and `KosyncClientTests` (stubbed transport).
- [x] 3.5a Certificate pins: the Android client installs `OpdsTrust` before anything connects (`KosyncTrustTest`, with a body request); the iOS client uses `OpdsTrustDelegate`. Settings describe an untrusted certificate and offer to trust it.
- [x] 3.5b Review fixes, both platforms, case for case: a pull has a 4 second connect and read timeout (`KosyncClientTest`, `KosyncClientTests`); a book is not pushed in a session until its pull was answered or a local record existed (`KosyncSyncTest`, `KosyncSyncTests`); no redirect is followed; only `http` and `https`, clear text only to a local host (`KosyncAddress`); a body over 1 MiB is unreachable. Each test was seen to fail with its fix removed.
- [x] 3.6 Device check against a real KOReader sync server.
  Seen (2026-12-19, API 36 emulator, against `scripts/kosync-server.mjs` on 5002): Test connection sends `GET /users/auth 200`. For an EPUB on the device, opening it sends `GET /syncs/progress/<id> 200` and `PUT /syncs/progress 200`, and a page turn sends another `PUT /syncs/progress 200`. A book still streamed from WebDAV sends nothing (the documented shortcut); after `Download it` and an app restart, the scanned copy on the device syncs.
  Seen (2026-12-20, iPhone 17 Pro simulator, iOS 27.0, against `koreader/kosync:latest` in Docker on 5003): Test connection says `The server accepted this account.` Opening `Fine Print` and turning to `Page 2 of 3` wrote `progress: "2"` and `percentage: 0.5` to the server. With the server progress set to `3` and percentage `1`, reopening the book moved it to `Page 3 of 3`. Not seen: a conflict between two positions, and a real KOReader sync server on Android (the mock on 5002 only).

## 4. Release notes and gates

- [x] 4.1 One line in `RELEASE_NOTES.md`, four languages. Not added: Play's text in fr-FR is 496 characters now, and any line passes 500. Add it when a release makes room.
  Done: the unreleased notes were regrouped and carry the sync line in four languages.
- [x] 4.2 `pnpm lint`, `pnpm spec:validate`, `pnpm spec:guard`. Run 2026-12-19: `pnpm lint` passed (it includes `spec:validate` and `spec:guard`).

## Notes

- Pull is capped at four seconds and runs just before the reader reads its recorded position.
  Push waits half a second on iOS and runs on its own scope, so a burst of page turns sends the
  last one. A book sends nothing until its pull was answered, or a local record existed when it
  opened, so a pull that failed cannot be followed by a push of position 0. Neither blocks reading. A failed push is not queued: the next save sends the place.
- shortcut: a book with no file on the device (SMB, HTTP streams) is not named, so not synced.
- shortcut: a book never opened here has no local record. The pull reads the server against a
  start-of-book stand-in and saves only when the server is ahead.
- shortcut: a conflict that the merge calls "both moved" resolves to the further position with no notice.

- Ticks in 1 and 2 mean host tests pass. The Kosync client has no test against a server: it is a
  thin transport over tested request builders and parsers (3.5 and 3.6 cover it).
- Android keeps `KosyncAccount` in `core:model`, the client in `core:kosync` and the store in
  `core:persistence`, so no module depends on a sibling it does not need.
