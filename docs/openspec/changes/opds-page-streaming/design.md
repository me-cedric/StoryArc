# Design

## Both platforms

- **Model.** `OpdsEntry` gains `pageStream: OpdsPageStream?` with `template` (a string that holds
  `{pageNumber}`) and `count`. A pure rule builds the entry from a stream link. It returns nil when
  the template has no `{pageNumber}`, the count is below 1 or above 10 000, or the resolved address
  is not `http` or `https`. The Atom and JSON parsers both call it. The Atom attribute is
  `pse:count`; the JSON property is `pse:count` in the link's `properties`.
- **Template stays a string.** A `URL` percent-encodes braces. The parser keeps the template as a
  string, as the search template already is (`OpdsDocument.resolveTemplate`).
- **Page address.** `OpdsPageStream.pageURL(index, maxWidth)` replaces the two placeholders with
  integers. Nothing else of the feed enters the address. The result is checked by the page fetcher
  with the existing origin rule (`OpdsOrigin.isFetchable`, `downgrades`, `admits`).
- **Reader path, no second pipeline.** `PageStreamArchive` is a `ComicArchiveReading`. Its pages
  are `PageEntry(path: "0001", ...)` for each index; `data(for:)` asks a fetch closure for the
  page. The reader, the page decoder and its pixel limits are unchanged.
- **Address of a stream.** The reader opens a publication by an address string, and re-opens it
  from that string. A stream gets `storyarc-pse://stream?count=N&template=<encoded>`, built and
  parsed by `PageStreamAddress`. `ComicArchiveOpener.open(fileAt:)` (iOS) and
  `PublicationAccess.openArchive` (Android) recognise it first and build the archive with a
  fetch closure that the app registers once, as it registers `HttpSource` today. The identity of
  the publication is that address, so local progress follows the existing rule.
- **Fetch closure.** The app registers `SourcePageTransport`, which sits beside
  `SourceRangeTransport` and reuses its credential lookup. One GET, no `Range`. It applies the
  origin rules, sends the credential only to the configured origin, uses the pin set of the
  catalogue, and reads at most 32 MiB of body: it refuses at the first byte over the limit and it
  never sizes a buffer from `Content-Length`. Status other than 200 is an error. Decoding is
  the reader's, under its existing limits.
- **Width.** `{maxWidth}` is 1600 until the reader supplies a width. A server that ignores it
  still sends a full page.
- **Offer.** In the entry detail, a button *Read without downloading* shows when
  `entry.pageStream` is set. It builds the address, makes a `Publication` from the entry (title,
  series, page count, format CBZ) and calls the same `onOpen` as every other action. The line "no
  download" does not show for a stream-only entry.
- **Strings.** One new string, in four languages, in each platform's resources.

## iOS

`OpdsPageStream` and `OpdsEntry.pageStream` in `Catalogue/OpdsFeed.swift`; parser edits in
`OpdsAtom.swift`, `OpdsJson.swift`, `OpdsWire.swift`. `PageStreamArchive`, `PageStreamAddress` in
`Formats`; the opener hook in `Formats/RemoteSources.swift` and `ComicArchive.swift`.
`SourcePageTransport` in `LibraryFeature`, registered in `App/StoryArcApp.swift`. Button in
`CatalogueDetailView` / `CatalogueFormatChoice`.

## Android

`OpdsPageStream` and `OpdsEntry.pageStream` in `core:catalogue`; parser edits in `OpdsAtom.kt` and
`OpdsJson.kt`. `PageStreamArchive`, `PageStreamAddress` in `core:format`; the hook in
`PublicationAccess`. `SourcePageTransport` in `feature:library`, registered in `AppDependencies`.
Button in `CatalogueDetailScreen`.

## Mock server

Host tests use a stub fetch closure, so they need no route. A `--pse` flag on
`scripts/opds-server.mjs` is left for the run on a device, and is an open task.

## Check

- Host: the parser tests (Atom and JSON, case for case), `PageStreamAddressTests`,
  `PageStreamArchiveTests`, `SourcePageTransportTests` on both platforms.
- Open: a run against the mock server with `--pse` on a device or simulator.
