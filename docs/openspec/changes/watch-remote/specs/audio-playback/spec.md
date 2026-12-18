# Spec Delta

## Purpose

Playback of audiobooks and read aloud: the player, its controls and the system surfaces that drive it, such as the lock screen, a car and a watch.

## ADDED Requirements

### Requirement: A watch controls playback

A paired watch SHALL control narrated audio and read aloud through the system's own media
controls, with no app of ours on the watch.

#### Scenario: A narrated book
- **WHEN** a narrated book plays and the phone is in a pocket
- **THEN** the watch shows the title, the author or chapter, the cover, the elapsed time and the time left
- **AND** it offers play, pause, skip back fifteen seconds and skip forward thirty seconds, the same intervals as the player

#### Scenario: Read aloud
- **WHEN** the voice reads a publication
- **THEN** the watch shows the title and the cover, and offers play, pause and sentence skip
- **AND** it shows no total time and no scrubber, because a voice has no length

#### Scenario: Speed
- **WHEN** a listener plays at a speed other than normal and pauses from the watch
- **THEN** the watch still shows that speed, and playing again resumes at it

#### Scenario: Nothing to control
- **WHEN** the session ends or the book runs out
- **THEN** the watch controls are withdrawn, and the watch offers no play for a book that has finished

#### Scenario: Data stays on the phone
- **WHEN** the watch controls playback
- **THEN** no audio file, position or title is stored on the watch by the app or sent to any service
