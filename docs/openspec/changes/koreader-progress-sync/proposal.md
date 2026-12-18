# KOReader progress sync

**Platforms: iOS and Android.**

## Why

Folders, SMB shares and OPDS catalogues cannot store progress. A reader with a phone and an
e-ink tablet has two separate positions. A KOReader sync server (kosync) is small and
self-hosted, and KOReader and Readest already use it.

## What changes

- Settings holds one optional sync server: address, user name and key. The key goes to the
  platform secure store.
- A pull when a book opens and a push when a position is saved send the position to the
  server, with the conflict rule of `reading-progress`.
- The book is named on the server the way KOReader names it: the partial MD5 of the file.
- EPUB and PDF first. Comics: a page-based file (CBZ, CBR) is named and mapped like a PDF, by
  page number. A KOReader device reads such a file by page too. A comic from a server with no
  file on the device is not synced here.
- An unreachable server is grey and never blocks reading.
- Check of existing code: no kosync or KOReader code exists in either app. This change builds
  the whole feature.

## Capabilities

### Modified Capabilities

- `reading-progress`: a new requirement, *Sync through a KOReader sync server*.

## Non-goals

- No account creation in the app. The reader registers on the server or in KOReader.
- No conversion of a Readium locator to a full KOReader xpointer. EPUB is exact to the chapter
  and to the percentage, not to the paragraph.
- No new backend, no relay. The app talks only to the server the reader typed.

## Split of this change

The pure parts, the client and the account storage are built on both platforms. The Settings
screen and the hooks in the readers need a device to prove and are open tasks.
