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
      the kosync tests already drive, and a TLS handshake needs a simulator-free server that does
      not exist for iOS yet. Open: 6.5.

## 3. Add a server and browse

- [ ] 3.1 Add-server form on both platforms, with snapshot tests (catalogue entry, light and dark).
- [ ] 3.2 Library list and book list screens, grey when unreachable.
- [ ] 3.3 Book detail with files and chapters.

## 4. Play a book

- [ ] 4.1 Download the files of a book through the existing download path, token in a header.
- [ ] 4.2 Open the downloaded book in the existing player, with the server chapters.

## 5. Progress

- [ ] 5.1 Push on save and pull on open for a downloaded book, using the mapping of 2.3.
- [ ] 5.2 Grey status row in Settings, as for kosync.

## 6. Checks that need a device or a server

- [ ] 6.1 Mock server `scripts/audiobookshelf-server.mjs` on port 5004, row in AGENTS.md section 7.
- [ ] 6.2 Run against a real Audiobookshelf server: login, browse, download, play, progress.
- [ ] 6.3 `pnpm snap:ios:record` for the new screens on a simulator.
- [ ] 6.5 iOS pin test against a self-signed server. It must prove that the per-task delegate
      forwards the challenge to `OpdsTrustDelegate`. `KomgaTrustTests` has the pattern (an
      `openssl` certificate, imported with `kSecImportToMemoryOnly`, behind an `NWListener`), but
      its `TLSServer` is private to that file, so the helper must move to a shared test target first.
- [ ] 6.4 `RELEASE_NOTES.md` line in four languages, when the source screens land (a line now
      would announce a feature the reader cannot use).
