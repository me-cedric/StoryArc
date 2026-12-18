# OPDS page streaming

**Platforms: iOS and Android.**

## Why

Some catalogues (Kavita, Komga, Ubooquity) offer a comic as a stream of single pages
(OPDS-PSE) as well as, or instead of, an archive. A reader on a slow link or a full phone
wants to open the comic and read it, with no full download.

## What changes

- The feed parser of each platform reads the stream link of an entry: relation
  `http://vaemendis.net/opds-pse/stream`, the `pse:count` attribute and the `{pageNumber}` and
  `{maxWidth}` placeholders. Atom and OPDS 2.0 both.
- An entry with a stream link shows a second action, *Read without downloading*, beside the
  existing ones. The existing *Read* and the format list do not change.
- The reader opens the stream through the same comic reader path as every other archive. The
  stream is one more `ComicArchiveReading` whose page
  bytes come from one request per page.
- Each page request carries the credential and the certificate pins of the catalogue and obeys
  the origin rule that the OPDS client already applies to links.
- Reading position is kept locally by the existing rule.

## Check of existing code

- Search of both apps for `opds-pse`, `pse:count` and `vaemendis`: no match. Nothing is built.
- A Kavita chapter is not read page by page today. The app downloads it, or reads a CBZ by
  HTTP `Range` requests (`HttpSource`, `SourceRangeTransport`). There is no per-page path to
  reuse. The reuse is of the reader path: `ComicArchiveReading`, the page decoder and its limits,
  `PublicationAccess` (Android) and `ComicArchiveOpener` (iOS).

## Capabilities

### Modified Capabilities

- `opds-catalog`: a new requirement, *Page streaming*.

## Non-goals

- No `pse:lastRead` write-back or read. Progress stays local, as `reading-progress` defines.
- No prefetch of more than a small window, no disk cache of streamed pages, no offline copy.
  A reader who wants the comic offline downloads it.
- No change to the mock server default. A flag adds the page route.
