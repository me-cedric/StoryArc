## ADDED Requirements

### Requirement: Sync through a KOReader sync server

The app SHALL let the reader configure one KOReader sync server and SHALL keep one position
for each book across this app and KOReader devices that use the same account. The local store
SHALL stay the authority. The server SHALL be a place the reader configured.

#### Scenario: Configure the server
- **WHEN** the reader enters an address, a user name and a password in Settings
- **THEN** the app stores the address and the user name, and stores only the hash that KOReader sends as the key, in the platform secure store
- **AND** the key is never written to preferences, logs, backups or diagnostics

#### Scenario: Name the book
- **WHEN** the app syncs a file
- **THEN** it names the book on the server with the partial MD5 of the file, made as KOReader makes it
- **AND** the same file gives the same name on both platforms and on a KOReader device

#### Scenario: Push on save
- **WHEN** the app saves a position for a book that has a file and a server is configured
- **THEN** it sends the position with a percentage and a progress string that KOReader can read
- **AND** a page-based file sends the page number, counted from one
- **AND** an EPUB sends the chapter as the document fragment

#### Scenario: Pull on open
- **WHEN** the reader opens a book and a server is configured
- **THEN** the app asks the server for that book and merges the answer by the conflict rules above
- **AND** a page-based file takes the remote page number, and an EPUB takes the remote percentage

#### Scenario: Server is unreachable
- **WHEN** the server does not answer, refuses the key, or has no record of the book
- **THEN** reading goes on from the local position without an error
- **AND** the server shows as unreachable in the grey style, not red
- **AND** a failed push is sent again on the next save

#### Scenario: A pull that failed does not overwrite the server
- **WHEN** the pull of a book failed or timed out, and the book had no local record before it opened
- **THEN** the app sends no position for that book in this session
- **AND** a pull that the server answered, with "no record" too, lets the book send positions again

#### Scenario: The server address is safe to send a key to
- **WHEN** the reader enters a server address
- **THEN** the app accepts only `http` and `https`, and `http` only for a host on the local network
- **AND** a request follows no redirect, and a redirect counts as an unreachable server
- **AND** an answer over one mebibyte counts as an unreachable server

#### Scenario: No server
- **WHEN** no server is configured
- **THEN** the app makes no request and nothing changes
