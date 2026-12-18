# Design

Source of the protocol: the Audiobookshelf API documentation (`audiobookshelf-api-docs`),
read on 2026-12-18. Fixtures are recorded JSON of those documented answers.

## Protocol

- `POST /login`, JSON `username` and `password`. 200 gives `user.token`. 401 is refused.
  The token is a bearer token, sent as `Authorization: Bearer <token>`.
- `GET /api/libraries` gives `libraries[]` with `id`, `name`, `mediaType` (`book` or `podcast`).
  Only `book` is listed.
- `GET /api/libraries/<id>/items?limit=<n>&page=<p>&sort=media.metadata.title` gives `results[]`,
  `total`. A minified item has `id`, `media.metadata` (`title`, `authorName`, `narratorName`) and
  `media.duration`, `media.numTracks`. Pages start at 0.
- `GET /api/items/<id>?expanded=1` gives `media.audioFiles[]` (`index`, `ino`, `duration`,
  `metadata.filename`) and `media.chapters[]` (`id`, `start`, `end`, `title`, in seconds from the
  start of the book).
- `GET /api/items/<id>/file/<ino>/download` gives the bytes of one audio file.
- `GET /api/items/<id>/cover` gives the cover image.
- `GET /api/me/progress/<id>` gives `currentTime`, `duration`, `isFinished`, `lastUpdate`
  (milliseconds). 404 is no record.
- `POST /api/me/sync-local-progress` with `localMediaProgress[]` (`libraryItemId`, `currentTime`,
  `duration`, `progress`, `isFinished`, `lastUpdate`). The server keeps the record with the newer
  `lastUpdate`. shortcut: the docs mark this route deprecated. `PATCH /api/me/progress/<id>` is the
  plain route, but Android `HttpURLConnection` refuses PATCH (found by the first client test).
  Both platforms use the POST route so they stay the same. Move to PATCH when the route goes.

## Decisions

- Download, not stream. The player takes files, and a stream URL needs the token in the URL
  (`contentUrl` plus `?token=`). A download sends the token in a header. shortcut: no streaming;
  upgrade when the player takes an authenticated remote source.
- No play session. `POST /api/items/<id>/play` opens a server session that must be closed.
  The progress routes keep one position for each book and need no session.
- Position mapping. The server holds seconds from the start of the book. The app holds
  `Listening(part, partCount, offset, of)`. A pure function maps both ways from the list of part
  durations. A part past the end clamps to the last part.
- Merge. The remote record wears the local identity and goes through `ProgressMerge`, as
  kosync does. The remote carries `isFinished`.
- The password is used once to log in and is not kept. A 401 later means the token expired; the
  source asks the reader to sign in again.

## Security

- The pin (`OpdsTrust` on Android, `OpdsTrustDelegate` on iOS) is installed before anything
  connects, before a request body is written.
- No redirect is followed. A redirect is "unreachable".
- Only `http` and `https`. `http` with a credential to a public host is refused, by
  `refusesClearTextCredentials` of `WebDavAddress`.
- A response body is capped (4 MiB for JSON, 8 MiB for a cover). Timeouts are 15 seconds.
- Any failure is a typed error, never a crash. Unreachable is grey.

## Both platforms

- iOS: new SwiftPM target `Audiobookshelf` (depends on `StoryArcCore`, `Persistence`,
  `Catalogue`), tests in `AudiobookshelfTests`. Token in `CredentialStore`.
- Android: new module `core:audiobookshelf` (depends on `core:model`, `core:catalogue`,
  `core:persistence`). Token in `SourceSecretStore`.

## Build decisions

- A server is a `Source` of kind `audiobookshelfServer`. The sign-in token is stored in the
  catalogue's bearer format, so the download queue reads it back. The display name is
  `user · host`. The single-account store of section 2.4 is not used by this flow.
- Each audio file is one download in the existing queue, id
  `audiobookshelf:<source>:<item>:<ino>`. The files are then gathered into a folder of the book's
  own: hard links on Android (the folder reader does not follow symbolic links), with a copy when a
  link fails. The player reads that folder as one audiobook. On iOS the part downloads are removed
  after linking, so the library scan does not list each part as a book.
- The folder holds a note, `storyarc-audiobookshelf.json`: source, item, the seconds of each part,
  the server chapters and a title for each file. It is the only link from the folder to the
  server, and it goes when the folder goes. The reader of the folder takes chapters and titles
  from it; the format layer knows the file and two fields, nothing of the server.
- Part rule. A book of one file with chapters plays as its chapters: the parts are the chapters.
  A book of several files plays as files, each named by the chapter that starts in it, else by its
  file name. The position on the wire is seconds from the start of the book either way.
- Pull on open, at most 4 seconds. A start position never goes over a server position: a book
  opened with no local record and no server answer may not push in that session. Push on each
  saved listening position. Android keeps the map from book to account in memory, filled when the
  book is opened from the browser. iOS reads the note in the folder, so any route works.

## Mock server

`scripts/audiobookshelf-server.mjs` on port 5004, for the device checks. Row added to
AGENTS.md section 7. Built: see tasks 6.1.
