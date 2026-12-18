## ADDED Requirements

### Requirement: Narration from media overlays

The app SHALL detect an EPUB 3 publication that carries media overlays, and SHALL offer its
narration where it offers read aloud. When a publication has both, the narration SHALL be the
default and the synthetic voice SHALL stay reachable.

Narration SHALL play the publication's own audio clips in reading order, with the passage being
narrated highlighted and the page following it. It SHALL use the same transport, lock-screen
controls, compact bar and position record as read aloud with a synthetic voice, and SHALL add no
second player surface. The audio SHALL be read from the publication only, and playing it SHALL
make no network request.

The overlay files are untrusted input. A file that is too large, that declares a document type,
or that points outside the publication SHALL be ignored as if it were absent, and SHALL NOT stop
the book from opening.

#### Scenario: A narrated book offers its narration
- **WHEN** a reader opens an EPUB 3 whose reading order carries media overlays
- **THEN** read aloud is offered as narration, and starting it plays the recorded audio rather than the synthetic voice
- **AND** the synthetic voice stays reachable from the same place

#### Scenario: A book with no narration is unchanged
- **WHEN** a reader opens an EPUB that carries no media overlay
- **THEN** read aloud behaves exactly as before, with the synthetic voice only

#### Scenario: The passage follows the audio
- **WHEN** narration plays
- **THEN** the passage whose clip is playing is highlighted, and the page moves to it
- **AND** when the clip ends, the next passage in the overlay is highlighted and its clip plays, across chapter boundaries

#### Scenario: Skip by passage
- **WHEN** a reader skips forward or back during narration
- **THEN** playback moves to the start of the next or the previous passage, labelled as a passage rather than as seconds

#### Scenario: Pause, resume and speed
- **WHEN** a reader pauses, resumes or changes the speed
- **THEN** the same controls that serve the synthetic voice do it, and a pause is never undone by an interruption that ends

#### Scenario: Where the narration got to
- **WHEN** narration has played for a while and the reader closes the publication
- **THEN** the position [`reading-progress`](../reading-progress/spec.md) records is the passage the narration reached, as a text position

#### Scenario: A damaged overlay
- **WHEN** an overlay file is oversized, declares a document type, or names audio outside the publication
- **THEN** that overlay is ignored, and the book opens and reads aloud as it would without it
- **AND** when no usable overlay remains, narration is not offered

#### Scenario: No network
- **WHEN** narration plays
- **THEN** no network request is made, and it plays with no connection
