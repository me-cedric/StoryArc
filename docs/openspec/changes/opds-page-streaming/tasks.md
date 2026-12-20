# Tasks

A tick means the code exists and a host check asserts it. It does not mean anyone saw it on a device.

## 1. Feed model and parsers

- [x] 1.1 Test first: `OpdsPageStreamTests.swift` and `OpdsPageStreamTest.kt` (Atom and JSON, valid link, no placeholder, count 0, count over the cap, non-web address, page address build).
- [x] 1.2 iOS: `OpdsPageStream`, `OpdsEntry.pageStream`, Atom and JSON parsing.
- [x] 1.3 Android: the same, in `core:catalogue`.

## 2. Archive and address

- [x] 2.1 Test first: `PageStreamTests.swift` and `PageStreamTest.kt` (address round trip, page list, one fetch per page, refusal of an oversize or failing page, other pages stay readable).
- [x] 2.2 iOS: `PageStreamAddress`, `PageStreamArchive`, opener hook.
- [x] 2.3 Android: the same, in `core:format`, hook in `PublicationAccess`.

## 3. Fetch

- [x] 3.1 Test first: `SourcePageTransportTests.swift` and `SourcePageTransportTest.kt` (credential only to the configured origin, no downgrade, not `http(s)`, body limit).
- [x] 3.2 iOS: `SourcePageTransport`, registered in `StoryArcApp`.
- [x] 3.3 Android: `SourcePageTransport`, registered in `AppDependencies`.

## 4. Screen

- [x] 4.1 iOS button in `CatalogueDetailView`, string in four languages.
- [x] 4.2 Android button in `CatalogueDetailScreen`, string in four languages.
- [x] 4.3 Android snapshot of the detail with the button, looked at in light and dark.
- [x] 4.4 iOS snapshot of the detail with the button, entry 29 (`FeatureScreenCatalogueTests`), looked at in light, dark and largest. The label was the accent on its own tint (3.9:1 light, 3.5:1 dark): now the primary text colour. The cover fills most of the first screen, so the actions sit at the bottom edge; that is the layout of every catalogue entry.

## 5. Open checks

- [x] 5.1a Android emulator: the `--pse` route on `scripts/opds-server.mjs`, and a read of a comic from it.
  Seen (2026-12-19, API 36 emulator, `scripts/opds-server.mjs --pse` on 4444): added `http://10.0.2.2:4444/opds`, reached the catalogue browser for the source through the remote search row, opened `All publications`, `Panel Stream`, `Read without downloading`. The reader showed `Page 1 of 3`, `Page 2 of 3` and `Page 3 of 3`; the mock logged `GET /pse/comic/0?width=1600` twice, then `1` and `2`; page 1 drew the red gradient and page 3 the green. Also seen (2026-12-20, same emulator, sources seeded with `--feed /opds` and `scripts/opds-server.mjs` on 4444): Library overflow → Settings → Your libraries → Attic Catalogue (`Available · 0 titles`) → Browse closed Settings, selected the Library tab, and showed the browser with `All publications, 11 titles`, `Series, 2 titles` and `Members only`.
- [x] 5.1b iOS simulator: the same read from the `--pse` route.
  Seen (2026-12-19, iPhone 17 Pro simulator, iOS 27.0, `scripts/opds-server.mjs --pse` on 4444): search `Bright` returned the remote row `Bright Panels, Ada Lovelace, From StoryArc Test Catalogue`; tapping it opened the source browser with `All publications`, `Series` and `Members only`; `All publications` → `Panel Stream` → `Read without downloading` showed `Page 1 of 3`, `Page 2 of 3` and `Page 3 of 3`, and the mock logged `/pse/comic/0?width=1600`, `1` and `2`. The saved `/opds` navigation root lists 0 titles; on that pass it had no browse action, and the browser was reached through the remote search row. Also seen (2026-12-20, same simulator, sources seeded with `--feed /opds` and `scripts/opds-server.mjs` on 4444): Settings → Your libraries → Attic Catalogue (`0 titles`, `Available`) → Browse closed Settings, selected the Library tab, and showed the browser with `All publications, 11 titles`, `Series, 2 titles` and `Members only`.
- [ ] 5.1c iOS: the same read from a real OPDS server.

## 6. Release notes and gates

- [x] 6.1 No line added: the Play text already passes 500 characters in each language (550 to 651), so a line would be refused by `pnpm release`. Reported to the owner.
- [x] 6.2 `pnpm lint`, `pnpm spec:validate`, `pnpm spec:guard`, and the platform gates.
