# EPUB media overlays: narration with the spoken passage highlighted

## Why

Some EPUB 3 books carry a narrator's recording and a SMIL file that ties each passage of text to
a span of audio. A reader of such a book today hears only the synthetic voice, or nothing. The
narration is in the file and goes unused.

Checked against the source first. Nothing is built: a search of both apps, the scripts and the
specs for `mediaoverlay`, `media-overlay` and `smil` finds only the audiobook player's own
unrelated uses. What exists and is reused:

- Read aloud with a synthetic voice, on both platforms (`read-aloud-beyond-the-reader`): the
  spoken-passage highlight, the page that follows, the position record, and the one player with
  its transport, lock-screen controls and compact bar.
- The player's source seam (`PlaybackSource` on iOS, the read-aloud service on Android). A
  second source needs no second player.
- Both apps' own ZIP readers over untrusted archives.

What each toolkit gives (see `design.md`): Readium Swift 3.11.0 has a SMIL parser and a guided
navigation service. Readium Kotlin 3.3.0 has only a legacy, unused SMIL model and no navigator or
publication support. The two differ, so this change parses the SMIL itself, once, mirrored.

## What changes

- A publication that carries media overlays is detected when it opens.
- Where read aloud is offered, the narration is offered instead of the synthetic voice, and is
  the default when both exist.
- The narration plays the audio clips in order. The passage being narrated is highlighted and
  the page follows it.
- Pause, resume, skip by passage and speed work through the existing transport.
- The position is written by the existing progress rule, as a text locator.
- The SMIL is untrusted input: size cap, element cap, no DTD, no external entity, and every
  reference must stay inside the publication.
- The audio is read from the publication only. No network request is added.

## Capabilities

- `ebook-reader`: one new requirement, *Narration from media overlays*, with its scenarios.

## Non-goals

- Authoring or editing overlays.
- Word-level highlighting. The unit is the passage the SMIL names.
- Styling the active class (`-epub-media-overlay-active`). The app's own highlight is used.
- Overlays on fixed-layout EPUB. That reader never reaches the read-aloud path.
- Mixing narration and the synthetic voice in one session.

## Other platform

Both apps in this change. Desktop clients have no EPUB read aloud and are not in scope.
