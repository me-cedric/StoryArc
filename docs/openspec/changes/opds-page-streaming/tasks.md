# Tasks

A tick means the code exists and a host check asserts it. It does not mean anyone saw it on a device.

## 1. Feed model and parsers

- [ ] 1.1 Test first: `OpdsPageStreamTests.swift` and `OpdsPageStreamTest.kt` (Atom and JSON, valid link, no placeholder, count 0, count over the cap, non-web address, page address build).
- [ ] 1.2 iOS: `OpdsPageStream`, `OpdsEntry.pageStream`, Atom and JSON parsing.
- [ ] 1.3 Android: the same, in `core:catalogue`.

## 2. Archive and address

- [ ] 2.1 Test first: `PageStreamTests.swift` and `PageStreamTest.kt` (address round trip, page list, one fetch per page, refusal of an oversize or failing page, other pages stay readable).
- [ ] 2.2 iOS: `PageStreamAddress`, `PageStreamArchive`, opener hook.
- [ ] 2.3 Android: the same, in `core:format`, hook in `PublicationAccess`.

## 3. Fetch

- [ ] 3.1 Test first: `SourcePageTransportTests.swift` and `SourcePageTransportTest.kt` (credential only to the configured origin, no downgrade, not `http(s)`, body limit).
- [ ] 3.2 iOS: `SourcePageTransport`, registered in `StoryArcApp`.
- [ ] 3.3 Android: `SourcePageTransport`, registered in `AppDependencies`.

## 4. Screen

- [ ] 4.1 iOS button in `CatalogueDetailView`, string in four languages.
- [ ] 4.2 Android button in `CatalogueDetailScreen`, string in four languages.
- [ ] 4.3 Android snapshot of the detail with the button, looked at in light and dark.
- [ ] 4.4 iOS snapshot of the detail with the button: needs a simulator.

## 5. Open checks

- [ ] 5.1 `--pse` route on `scripts/opds-server.mjs`, and a read of a comic from it on a simulator and an emulator: needs a device.

## 6. Release notes and gates

- [ ] 6.1 One line in `RELEASE_NOTES.md`, four languages, if the Play text stays under 500 characters.
- [ ] 6.2 `pnpm lint`, `pnpm spec:validate`, `pnpm spec:guard`, and the platform gates.
