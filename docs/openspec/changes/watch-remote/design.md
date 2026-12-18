# Design: a playback remote on the wrist

## What the system gives

- **Apple Watch.** The Now Playing app, the Smart Stack card and AirPods controls drive any
  iPhone app that publishes `MPNowPlayingInfoCenter` and `MPRemoteCommandCenter`. The watch
  draws skip buttons when `skipBackwardCommand` and `skipForwardCommand` are enabled, and
  previous and next track otherwise. Elapsed time and duration give the time left.
- **Wear OS.** The system media controls on the watch follow the phone's `MediaSession`.
  Title, artist, artwork, duration, position and speed come from the session's player.
  Play, pause, previous and next come from the player commands.

## What the app publishes

Checked against the source, 2026-12-18. Both platforms hold one session for narrated audio and
the voice. The audit table says where a gap was found.

| Field | iOS | Android |
| --- | --- | --- |
| Title, author or chapter | published | published, both sources |
| Cover | published, cached per book | published, replaced in place |
| Elapsed, total | total only where one exists | from the player; a voice states none |
| Rate | published; **no default rate** | from the player, both sources |
| Media type | **missing** | `MEDIA_TYPE_AUDIO_BOOK_CHAPTER` |
| Play, pause, toggle | enabled | player commands |
| Skip 15 s, 30 s | enabled, `preferredIntervals` | seek commands plus two session commands |
| Previous, next | chapter or sentence | chapter or sentence |

## iOS fix

`NowPlaying.publish()` builds the info dictionary inline under `#if os(iOS)`, so no host test
reads it. Move the facts into `NowPlayingFields`, a value outside the `#if`: title, detail,
elapsed, total, rate, default rate. `NowPlaying` maps it to the `MP...` keys and adds the
media type `.audio`. A host test builds the fields from a real `PlayerCentre` for a narrated
source and for a voice.

The rate rule: the published rate is the speed while playing and 0 while paused, which the
system needs to stop its clock. The default rate is always the chosen speed.

## Android

No code change. The two gaps a watch could expose are device-dependent and cannot be shown by
a unit test:

- Whether the Wear OS controls draw the two skip buttons for a narrated book. The player
  commands `COMMAND_SEEK_BACK` and `COMMAND_SEEK_FORWARD` are offered to every controller at
  15 s and 30 s, so a watch that draws a rewind and a fast-forward button gets the right
  interval. For a folder of files such a seek stops at a file boundary, which the app's own
  controls do not. A watch that draws custom buttons gets the boundary-crossing session
  commands.
- Whether the voice shows its sentence skip on the watch. The voice offers previous and next
  as the chapter move and the sentence skip as a session command.

## Decision: no watch app

See the proposal. The cost is two targets, a phone-to-watch channel on each platform and a
store listing each. The benefit, a sleep timer and a chapter list on the wrist, is not
something the system controls lack in a way that stops a listener. ADR-0001 would bind a
later app to SwiftUI on watchOS and Compose for Wear OS. If the owner asks for one, the first
steps are in the tasks, under "If the owner decides for a watch app".

## Archive note

`audio-playback` is not a main spec yet. `audiobooks-and-playback` creates it. Archive that
change first. Then this delta adds its one requirement, and its `## Purpose` is dropped.
