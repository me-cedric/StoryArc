# A playback remote on the wrist

## Why

A listener wants to pause, skip and read the time left from a watch, with the phone in a
pocket. Both watches already do the work if the phone app publishes its session fully:
Apple Watch's Now Playing app drives any iPhone app that fills `MPNowPlayingInfoCenter` and
`MPRemoteCommandCenter`. Wear OS shows the media controls of any phone app that has a
`MediaSession`. So the first question is what the app publishes, and the second is whether
a watch app of our own adds anything.

## Checked first

A search of both apps with `grep -rn` found the session already published on both platforms.
Nothing in this change builds a watch surface that exists.

iOS (`NowPlaying.swift`, one object for narrated audio and for the read-aloud voice):
title, artist or chapter, cover, elapsed time, total time where one exists, playback rate,
play, pause, toggle, skip back 15 s and forward 30 s (`preferredIntervals`), previous and next
(chapter or sentence), and a scrubber where a total exists. `TransportCommandsTests` covers
which commands a source of each kind offers.

Android (`PlaybackService`, one `MediaLibrarySession` for the decoder and for the voice
through `VoicePlayer`): title, chapter, author, cover, duration and position from the player,
speed, play, pause, previous and next, `COMMAND_SEEK_BACK` and `COMMAND_SEEK_FORWARD` at
15 s and 30 s, and the two skip buttons as session commands. The skip commands are open to
every controller, not only the browsing ones (`ControllerAccessTest`).

What is missing, and only on iOS:

- `MPNowPlayingInfoPropertyDefaultPlaybackRate`. The app publishes rate 0 while paused, so the
  system has no speed to show or to resume with when a listener sets 1.5x.
- `MPNowPlayingInfoPropertyMediaType`. The system is not told that this is audio.
- The published fields are built inside an `#if os(iOS)` method, so no host test reads them.

Android has no gap that a unit test can show. What Wear OS draws from a session, and
whether its media controls show the two skip buttons for a narrated book, depends on the
watch. That is a device check, recorded as an open task.

## What changes

- iOS publishes the default playback rate and the media type, from a value that a host test
  reads.
- The spec states what a watch controls: play, pause, skip in both directions, the title and
  the time left, for narrated audio and for read aloud.

## Decision: no watch app of our own

A watch app would add a sleep timer and a chapter list on the wrist. Two facts decide against
it for now:

- Neither is something the system controls lack in a way that stops a listener. The sleep
  timer and the chapter list are one tap away on the phone, and a listener on the wrist is by
  definition carrying it.
- A remote needs a channel to the phone: WatchConnectivity on iOS and the Wearable Data Layer
  on Android. Standalone playback needs the audio files on the watch, which is a download
  and storage feature of its own. Each is a new target, a new build lane and a new store
  listing, and each must be SwiftUI or Compose for Wear OS under ADR-0001.

Reopen the question if a reader asks for a sleep timer or a chapter list on the wrist, or if
the device check shows that Wear OS offers no skip control for a narrated book. The tasks list
the first step for each platform, so the owner can decide without a new study.

## Capabilities

- `audio-playback`: one added requirement, the watch as a remote. The capability is still in the in-flight `audiobooks-and-playback` change, so this delta adds to it and does not modify a main spec.

## Non-goals

- A watch app, a complication or a tile.
- Any new channel between phone and watch.
- Changing the skip intervals.

## Other platform

Android needs no code change. The two platforms already publish the same set.
