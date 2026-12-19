## ADDED Requirements

### Requirement: Add an Audiobookshelf server

The app SHALL let the reader add an Audiobookshelf server as a source with an address, a user
name and a password. The app SHALL talk only to the server the reader typed.

#### Scenario: Log in
- **WHEN** the reader enters an address, a user name and a password
- **THEN** the app logs in and stores the address, the user name and the token
- **AND** the token is stored only in the platform secure store, and the password is not stored
- **AND** neither value is written to preferences, logs, backups or diagnostics

#### Scenario: Refuse an unsafe address
- **WHEN** the address is not `http` or `https`, or is `http` to a public host
- **THEN** the app refuses it and sends no request
- **AND** `http` to a host on the local network is allowed

#### Scenario: Wrong password
- **WHEN** the server refuses the user name or the password
- **THEN** the app says so in the add form and stores nothing

#### Scenario: Server is unreachable
- **WHEN** the server does not answer
- **THEN** the source shows in the grey style, not red
- **AND** the library and the downloads stay usable

#### Scenario: Redirect to another origin
- **WHEN** the server answers with a redirect
- **THEN** the app follows none and treats the server as unreachable, so no credential leaves for another host

### Requirement: Browse audiobook libraries

The app SHALL list the audiobook libraries of the server and the books in each. A podcast
library SHALL NOT be listed.

#### Scenario: List libraries
- **WHEN** the reader opens the source
- **THEN** the app lists each library of the server whose media type is a book

#### Scenario: List books
- **WHEN** the reader opens a library
- **THEN** the app lists its books with title, author, narrator and duration, and the cover when the server has one
- **AND** a long library is read in pages

#### Scenario: Book detail
- **WHEN** the reader opens a book
- **THEN** the app shows its audio files in order and its chapters

### Requirement: Download and play a book

The app SHALL download the audio files of a book through the existing download path and SHALL
play it in the existing player. The token SHALL travel in a header, never in a URL.

#### Scenario: Download
- **WHEN** the reader downloads a book
- **THEN** the app fetches each audio file in order with the token in the `Authorization` header
- **AND** the book is then a local audiobook that plays offline

#### Scenario: Chapters
- **WHEN** the server gives chapters for the book
- **THEN** the player shows them as its chapters

### Requirement: Audiobookshelf titles in the library

The books of an Audiobookshelf source SHALL join the library, because a configured server is not a place to
go. The reader SHALL be able to reach what the library does not hold through the server's own browser.

#### Scenario: An Audiobookshelf source is added
- **WHEN** an Audiobookshelf source answers
- **THEN** the first books of its book libraries are rows of the library, shown by the Library tab, Home and Search and counted in the source's "N titles"
- **AND** a source that holds more says so, and the rest stays in the server's own browser

#### Scenario: Opening a row
- **WHEN** the reader keeps or opens a row of an Audiobookshelf source
- **THEN** the audio files go through the download queue and are gathered into the book's folder, as they are from the server's own browser

#### Scenario: Searching within an Audiobookshelf source
- **WHEN** the library is narrowed to an Audiobookshelf source and the reader types a term
- **THEN** the app offers to open that server's own browser

### Requirement: Keep progress in step with the server

The app SHALL push a saved audiobook position to the server and SHALL merge the server position
on open by the conflict rules of `reading-progress`. The local store SHALL stay the authority.

#### Scenario: Push on save
- **WHEN** the app saves a position for a downloaded Audiobookshelf book
- **THEN** it sends the current time, the duration and the finished flag to the server

#### Scenario: Pull on open
- **WHEN** the reader opens a downloaded Audiobookshelf book
- **THEN** the app asks the server for its position and merges the answer by the conflict rules

#### Scenario: Server is unreachable on open or save
- **WHEN** the pull or the push fails
- **THEN** playback goes on from the local position without an error
- **AND** a failed push is sent again on the next save

#### Scenario: A pull that failed does not overwrite the server
- **WHEN** the pull failed or timed out and the book had no local record
- **THEN** the app sends no position for that book in this session
