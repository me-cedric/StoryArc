# Audiobookshelf server as a source

**Platforms: iOS and Android.**

## Why

Audiobookshelf is the main self-hosted audiobook server. A reader who runs one can reach it
today only through a file share, and gets no progress sync. A first-class source gives browse,
download and two-way position sync.

## What changes

- A reader adds an Audiobookshelf server: address, user name and password. The app logs in and
  keeps the token. The token goes to the platform secure store. The password is not kept.
- The app lists the audiobook libraries of the server, and the books in each.
- A book is downloaded through the existing download path and plays in the existing player.
- A saved position is pushed to the server. A pull on open merges the server position by the
  conflict rules of `reading-progress`.
- An unreachable server is grey and never blocks reading.
- Check of existing code (searched with `rtk proxy grep` in both apps on 2026-12-18): no
  Audiobookshelf client exists. The player (`audiobooks-and-playback`) is built and takes local
  files. This change builds the client and the source. It does not change the player.

## Capabilities

### New Capabilities

- `audiobookshelf-server`: add a server, browse libraries and books, download and play, sync progress.

## Non-goals

- Podcasts. A podcast library is not listed.
- Streaming. The player takes files, and a stream URL would need the token in the URL.
- No account creation or server administration.
- No new backend. The app talks only to the server the reader typed.

## Split of this change

Built first: the client, the wire types, the account storage and the pure progress rule, on
both platforms, tested against recorded JSON. The source screens, the download hook and the
reader hooks need a device to prove. They are open tasks.
