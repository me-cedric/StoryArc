# Design

## Foundation Models, as of iOS 26

Checked against Apple's documentation on 2026-12-18.

- `SystemLanguageModel.default.availability` is `.available`, or `.unavailable` with a reason
  (device not eligible, Apple Intelligence off, model not ready). Only `.available` shows the
  feature. Every other case hides it without a message.
- `LanguageModelSession(instructions:)` and `respond(to:)` make a text answer on the device.
- The context window is small, 4,096 tokens, and counts instructions, prompt and answer. A
  request over it throws, and the session stops responding. So each call uses a new session
  and a prompt far below the limit.
- A guardrail can refuse a prompt or a reply. Fiction trips it. The app treats it, and every
  other error, as one case: no recap, one plain line in the sheet.
- No network, no download by the app. Private Cloud Compute is a separate model and is not used.

## Long books: recap by chunk, then recap the recaps, bounded

The text up to the position is longer than the window, so one call cannot hold it.

1. Take the text up to the position, in reading order.
2. Cut it into chunks of at most 3,000 characters, at paragraph or word boundaries. At the
   worst case, CJK text, that is about 3,000 tokens, which leaves room for instructions and
   the answer.
3. Keep at most the last 20 chunks (60,000 characters). If more existed, the recap is marked
   partial, and the sheet says it covers the most recent part.
4. Summarise each chunk. Then join the summaries, cut them into chunks again, and summarise
   those, until one summary is left. At most 4 rounds. This ends because each round makes
   the text much shorter.

Why the bound: a whole-book pass on a long novel is 100 or more model calls. That takes
minutes and drains the battery, for a recap that is mostly about what the reader has
just read and forgotten. The last 20 chunks, about 30 pages, cover that. The cost is that an early plot point in a very long book can be missing,
and the sheet says so.

A cache keeps the result for the position, so a second request costs nothing.

## Pure parts, in StoryArcCore (`StorySoFar.swift`)

Host tested. No Readium and no Foundation Models in it.

- `StorySoFar.isAway(since:now:)`: true when 7 days or more have passed. `nil` is false.
- `StorySoFar.text(upTo:in:)`: from elements `(chapter, progression, text)` in reading order,
  keeps the elements of earlier chapters, and of the current chapter those whose progression
  is below the position. An element with no progression in the current chapter is dropped.
  Below, not at: the first visible element is not read yet.
- `StorySoFar.chunks(_:limit:)`: packs pieces into chunks, splits a long piece at whitespace.
- `StorySoFar.prepare(_:)`: chunks, and keeps the last 20 with a `isPartial` flag.
- `RecapModel`: the protocol, `summarise(_:step:)` with step `.part` or `.combine`.
- `StorySoFar.recap(chunks:model:)`: the map and reduce above.

## The model, in StoryArcEpub

- `EpubStorySoFar.swift`: `SystemRecapModel` implements `RecapModel` with a new
  `LanguageModelSession` for each call. `isAvailable` reads the availability.
  The text comes from Readium's `Content` iterator, the same one read-aloud uses. Each
  `TextualContentElement` becomes a `(chapter, progression, text)`. The chapter is the index
  of the resource in the reading order. The walk stops after the current resource.
- The model state is on `EpubReaderModel`: `recap` (idle, working, done, failed) and
  `awayOffer`. At open, the stored record's `updatedAt` feeds `isAway`. It is read before
  this session saves anything.
- The menu row is in `EpubReaderMenu.swift`, absent when the model is unavailable or the
  progression is 0. The sheet and the alert are in `EpubReaderView`.
- The sheet is a `NavigationStack` with a `ScrollView` and plain `Text`, a `.medium` and
  `.large` detent, and a Done button. A footnote labels the recap. Closing the sheet cancels
  the work.

## Cache and reading history

`Persistence/RecapStore.swift`: one `UserDefaults` key holding, per publication, the position
fraction (rounded to 1 percent), the text and the partial flag. One recap for each book,
replaced on a new position. `ProgressStore.clear()` clears it, as it clears `ReadingTimeStore`.
It is passed in the same way, so a test store never writes the app's defaults.

## Strings

`recap.title`, `recap.row`, `recap.working`, `recap.label`, `recap.partial`, `recap.failed`,
`recap.offer.title`, `recap.offer.message`, `recap.offer.accept`, `recap.offer.decline`,
in `EpubReaderFeature`, four languages. The recap text itself is in the book's language, as
the model answers; the instruction tells it to.

## Privacy

Text goes only to the on-device model. No network call, no analytics, no log of the text.
AGENTS.md section 2 holds.
