## ADDED Requirements

### Requirement: Opening a reading-list entry

Opening an entry of a Kavita reading list SHALL give the reader the same publication, with the
same reading position, as opening that chapter from the series or from search.

#### Scenario: A large comic from a list
- **WHEN** the reader opens a reading-list entry whose file is large
- **THEN** the file is received without being held whole in memory
- **AND** the app shows its progress while it arrives, and opens the reader when it is complete

#### Scenario: A chapter already kept on the device
- **WHEN** the entry's chapter is already kept on the device
- **THEN** the kept copy opens at once, with no request to the server

#### Scenario: The server will not send the file
- **WHEN** the file cannot be fetched
- **THEN** the message names the reason in plain words: the server did not answer, the sign-in was refused, the chapter was not found, the file was too large for the device's memory or space, or the connection stopped part way
- **AND** the message offers Try again
- **AND** it does not use one sentence for every cause

#### Scenario: One chapter on two routes
- **WHEN** the reader opens the same chapter from a reading list and from its series
- **THEN** both routes open one publication with one reading position
- **AND** a page read through one route is the place the other route resumes from

#### Scenario: A position is sent from a reading-list entry
- **WHEN** the reader leaves a reading-list entry
- **THEN** the position goes to the server with the library, series, volume and chapter of that entry
- **AND** an entry whose payload lacks any of those has them read from the server before the position is sent, and the position is held for the next connection if the server does not answer
