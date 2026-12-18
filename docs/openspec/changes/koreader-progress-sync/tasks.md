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

## 3. Wiring and screen (needs a device)

- [ ] 3.1 Settings rows: address, user name, password, test button. Strings in four languages.
- [ ] 3.2 Pull when a book opens and push on save, EPUB, PDF and page-based comics.
- [ ] 3.3 Grey state for an unreachable server.
- [ ] 3.4 Snapshot tests of the new rows on both platforms.
- [ ] 3.5 `scripts/kosync-server.mjs` on port 5002, row in AGENTS.md section 7.
- [ ] 3.6 Device check against a real KOReader sync server.

## 4. Release notes and gates

- [ ] 4.1 One line in `RELEASE_NOTES.md`, four languages, when the screen exists.
- [ ] 4.2 `pnpm lint`, `pnpm spec:validate`, `pnpm spec:guard`.

## Notes

- Ticks in 1 and 2 mean host tests pass. The Kosync client has no test against a server: it is a
  thin transport over tested request builders and parsers (3.5 and 3.6 cover it).
- Android keeps `KosyncAccount` in `core:model`, the client in `core:kosync` and the store in
  `core:persistence`, so no module depends on a sibling it does not need.
