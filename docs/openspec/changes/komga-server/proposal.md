# Komga as a source of its own kind

## Why

Komga and Kavita are the two main self-hosted comic servers. A reader adds Kavita as a
source of its own kind, with libraries, series, read lists and two-way progress. Komga is
reached only through OPDS, so a Komga reader gets no series structure, no read lists and no
progress on the server.

Checked against the source first. Nothing is built: a search of both apps, the scripts and
the specs for `komga` finds only OPDS fixtures, strings that name Komga as an example of an
OPDS catalogue, and a line in `opds-catalog`. What exists and is reused:

- The certificate pin flow: `OpdsTrust`, `CertificatePins`, `UntrustedCertificate`.
- The Basic rule of WebDAV: `refusesClearTextCredentials`.
- The download queue, the secure store and the progress rule that the Kavita source already
  uses. The Kavita client is the model for the structure.

What is missing: the Komga REST client, its wire types, the add flow, the browser, the
progress push and pull, and read lists and collections.

## What changes

- A reader adds a Komga server with its address and an API key, or a user name and password.
- The app lists the libraries, the series and the books of the server, with cover, title and
  progress, and reads a book through the reader that a downloaded file uses.
- The app pushes a position to the server and pulls the server position by the rule that
  `reading-progress` already states.
- The app lists the read lists and the collections of the server.
- A server that cannot be reached is grey. A rejected key is the one state that asks the
  reader to act.

## Capabilities

- `komga-server`: new. Connection, library structure, reading a book, progress, read lists
  and collections.

## Non-goals

- Writing anything but the read progress: no edit of metadata, no upload, no library scan.
- Komga's own page endpoints as a streaming source. A book is downloaded, as a Kavita
  chapter is. A later change can add page streaming.
- Server-side search, Komga's OPDS v2 feeds and the Kobo and KOReader sync routes.
- A version check. As for Kavita, a route the server does not know is the signal.

## Other platform

Both apps in this change. Desktop clients have no source browsing yet and are not in scope.

## Build order and state

The change is large. It is built in six pieces, each committed alone: the change itself; the
client and its wire types on both platforms; add a server and browse; read a book; progress;
read lists and collections. `tasks.md` records which pieces are built.
