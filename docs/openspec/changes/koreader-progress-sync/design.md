# Design

Source of the protocol: KOReader `plugins/kosync.koplugin` (`api.json`, `KOSyncClient.lua`) and
`frontend/util.lua` (`partialMD5`).

## Protocol

- Header `Accept: application/vnd.koreader.v1+json`, `x-auth-user`, `x-auth-key`.
- The key is the lowercase hex MD5 of the password.
- `GET /users/auth`: 200 accepted, 401 refused.
- `GET /syncs/progress/<document>`: 200 with `document`, `progress`, `percentage`, `device`,
  `device_id`, `timestamp`. A body with no `percentage` means no record.
- `PUT /syncs/progress` with a JSON body `document`, `progress`, `percentage`, `device`,
  `device_id`. 200 or 202 accepted.

## Document name

`partialMD5`: for `i` from -1 to 10, read 1024 bytes at offset `1024 << (2*i)` (256 for -1),
stop at the first read that returns nothing, and MD5 every sample read. The pure function takes
a `(offset, length) -> bytes?` reader, so it works over a local file and a ranged source.

## Progress mapping

- Percentage: `ReadingPosition.fraction`.
- Page-based position: progress is the page number from one; pull reads the page number, and
  falls back to the percentage when the string is not a number or is past the end.
- Reflowable position: progress is `/body/DocFragment[N]/body`, where N is the one-based
  chapter index the caller gives. Pull keeps the local locator and takes the percentage.
- shortcut: an EPUB is exact to the chapter, not to the paragraph; upgrade with an xpointer
  conversion when a reader asks.

## Merge

The remote record wears the local identity and goes through `ProgressPull.merging`, so the
table of ADR-0006 is not copied. A remote that is not finished never clears a local finished.

## Both platforms

- iOS: new SwiftPM target `Kosync` (depends on `StoryArcCore`), tests in `KosyncTests`.
  The key is kept in `CredentialStore` under a fixed reference.
- Android: new module `core:kosync` (depends on `core:model`), key kept in `CredentialStore`.
- Requests are built and answers parsed by pure functions. The transport is thin and is not
  unit tested without a server.

## Mock server

`scripts/kosync-server.mjs` on port 5002, for the device checks. Row added to AGENTS.md §7.
