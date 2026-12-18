# Design: EPUB media overlays

## What each toolkit gives

Looked up in the pinned sources before any code.

| | Readium Swift 3.11.0 (iOS) | Readium Kotlin 3.3.0 (Android) |
| --- | --- | --- |
| SMIL parsing | Yes. `SMILParser` in the streamer builds a `GuidedNavigationDocument` per reading-order item. | `SmilParser` exists in the streamer and builds the legacy `MediaOverlays` model. |
| Reaches the app | `Publication.guidedNavigationDocument(for:)`, through `SMILGuidedNavigationService`. | Nothing: `Publication` has no media overlay property, and the navigator does not use the model. |
| Audio playback | None. The navigator does not play overlays. | None. |
| Passage highlight | `DecorableNavigator` and a `Locator`. | `DecorableNavigator` and a `Locator`. |

The two differ, and iOS would have to be wrapped in a second model to match Android. So this
change parses the SMIL itself, once per platform, from the same rules, with the same cases in
the tests. The parser needs only the container's entry names and bytes. It does not need the
toolkit's manifest, which keeps the two platforms equal. The toolkit still draws the highlight
and moves the page.

## The shared rules (mirrored, pure)

`MediaOverlay` in `StoryArcCore` (Swift) and `core/model` (Kotlin), matched case for case.

- A passage is one `<par>`: the text reference (resource and optional fragment) and the audio
  reference (resource, `clipBegin`, optional `clipEnd`), in document order. A `<par>` with no
  `<text>` or no `<audio>` is skipped. `<seq>` nests, to depth 64.
- Clock values: full clock, partial clock, and timecount with `h`, `min`, `s`, `ms`, or a bare
  number of seconds. A value that is not finite, is negative, or does not parse drops the passage.
  A `clipEnd` that is not after `clipBegin` drops the passage.
- References resolve against the SMIL file's own path, are percent-decoded, and must stay inside
  the container. A scheme (`http:`, `file:`, `data:`) or an escaping `..` drops the passage. This
  is what keeps the audio inside the publication and the network out of it.
- Bounds: 1 MiB of SMIL for each file, 20 000 passages for the book, and a file holding
  `<!DOCTYPE` or `<!ENTITY` is refused whole before it is parsed. The parser is the platform XML
  parser with external entities off, behind that refusal.
- `MediaOverlayTrack` holds the passages in reading order (stable by the text resource's index in
  the reading order; a passage for a resource outside the reading order is dropped) and answers
  `start(at:)`, `next`, `previous` and `first(inResource:)`.
- Detection is by entry name: any `*.smil` entry. Cheap, and exact enough, because a track with
  no usable passage is the same as no narration.

## Where the audio comes from

The publication is a local file. Each audio resource a track names is copied once from the
container to a cache file, on first use, with a 200 MiB cap for each file, and played from there.
Both platform players want a file or a URL, and the container is a ZIP. The cache files are
deleted when the session ends. Nothing is fetched: a reference that is not a container entry has
already been dropped by the parser.

## One player

The narration is a second source in the existing seam, as the audiobook narrator and the synthetic
voice are.

- iOS: `OverlaySource` conforms to `PlaybackSource`, beside `SpokenSource`. `ReadAloudCentre.begin`
  takes either. It plays with `AVAudioPlayer`, and reports passage locators through the same
  `onSentence` closure, so the highlight, the page and the position record are the existing ones.
  Its `skipUnit` is `.sentence`, and the player already draws that as "passage"-neutral skip.
- Android: `NarrationController` implements `SpokenVoice`, so `ReadAloudHost`, `ReadAloudSource`,
  the notification, focus and noisy-audio handling are the existing ones. It plays with
  `MediaPlayer`.
- The locator for a passage is the text resource's href with `cssSelector` `#fragment`. Readium
  draws a decoration and moves the page from that.
- Speed: `AVAudioPlayer.rate` on iOS and `PlaybackParams` on Android, with the player's own
  speed values.
- Position: the passage locator goes through `SpokenPosition`, so it is the existing reflowable
  record.

## Offering it

Read aloud already has one control. When a track exists it starts the narration. The reader menu
gains one more row, "Read with the synthetic voice", shown only then, which starts the synthetic
voice. The choice is not stored: narration is the default every time.

## Fixture

`scripts/generate.py` builds `packages/test-fixtures/epub/narrated.epub`: two chapters, a SMIL
for each, and a short silent WAV with the clips cut from it. The manifest lists the expected
passage count and the first passage. A second case, `overlay-hostile.epub`, holds a SMIL with a
DOCTYPE and one that points at `http://`.

## Not decided here

Word-level highlight, and the `-epub-media-overlay-active` class. See the proposal.
