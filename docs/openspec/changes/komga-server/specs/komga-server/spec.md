## ADDED Requirements

### Requirement: Komga connection

The app SHALL connect to a Komga server with its base URL and either a user API key or a user
name and password, SHALL keep the secret only in the platform secure store, and SHALL NOT ask
the server for its version.

#### Scenario: Adding a server with an API key
- **WHEN** a user enters a Komga base URL and an API key
- **THEN** the app asks the server who the key belongs to, shows the account the server names, and saves the source
- **AND** the key is sent in the `X-API-Key` header and is written to the secure store, never to the source record

#### Scenario: Adding a server with a user name and password
- **WHEN** a user enters a Komga base URL, a user name and a password
- **THEN** the app authenticates with Basic authentication and saves the source on success
- **AND** the password is written to the secure store only

#### Scenario: Credentials over a clear connection
- **WHEN** the address starts with `http` and names a host that is not on the local network
- **THEN** the app refuses to send the credential, and states that it would travel unencrypted
- **AND** an `https` address, or an `http` address on the local network, is accepted

#### Scenario: A certificate that the system does not trust
- **WHEN** an `https` server presents a certificate that the system does not trust
- **THEN** the app sends no request and no credential, shows the fingerprint, and offers to pin that one certificate
- **AND** a pinned certificate is used for that host only

#### Scenario: A redirect to another origin
- **WHEN** the server answers a request with a redirect
- **THEN** the app does not follow it, so the credential never reaches another origin
- **AND** the source reports a failure of the server, not a crash

#### Scenario: Key or password rejected
- **WHEN** the server answers 401 or 403 to a request
- **THEN** the source is marked `unauthorized` with an explanation and an action to enter a new secret

#### Scenario: Server unreachable
- **WHEN** the server does not answer, or answers with a body larger than the app accepts
- **THEN** the source is grey, the library stays browsable and downloads stay readable
- **AND** no error is shown as a failure of the app

### Requirement: Komga library structure

The app SHALL mirror Komga's own structure, libraries, series and books, and SHALL prefer the
metadata Komga holds over the metadata in the file.

#### Scenario: Browsing a Komga source
- **WHEN** a user opens a Komga source
- **THEN** the app lists the libraries of that server, and entering one lists its series with cover, title and the count of books read

#### Scenario: Series with books
- **WHEN** a user opens a series
- **THEN** the app lists its books in Komga's number order, each with cover, title, page count and read state
- **AND** the primary action is "Continue", pointing at the first book that is not read, at the page Komga reports

#### Scenario: A long list
- **WHEN** a library or a series holds more entries than one page of the server
- **THEN** the app asks for the next page when the reader reaches the end of the list
- **AND** it never asks for the whole server in one request

#### Scenario: A library the server cannot read
- **WHEN** Komga marks a library as unavailable
- **THEN** the app shows it as unavailable and does not list its series

### Requirement: Reading a Komga book

The app SHALL read a Komga book through the same reader path as a downloaded file, and SHALL
treat a kept book as a download like any other.

#### Scenario: Opening a book
- **WHEN** a user opens a Komga book
- **THEN** the app downloads the file with the credential of that source, and opens it in the reader for its format

#### Scenario: Keeping a book on the device
- **WHEN** a user keeps a Komga book
- **THEN** it is listed in the library, attributed to that source, counted in the storage total and removed when the source is removed
- **AND** what the server says about it is cached with it, so it can be read with the server unreachable

#### Scenario: A book the server cannot serve
- **WHEN** Komga reports that a book is unsupported or in error
- **THEN** the app says so on that book and does not try to download it

### Requirement: Komga titles in the library

The titles of a Komga source SHALL join the library, because a configured server is not a place to go. The
reader SHALL be able to reach what the library does not hold through the server's own browser.

#### Scenario: A Komga source is added
- **WHEN** a Komga source answers
- **THEN** the books of its first series are rows of the library, shown by the Library tab, Home and Search and counted in the source's "N titles"
- **AND** a source that holds more says so, and the rest stays in the server's own browser

#### Scenario: Opening a row
- **WHEN** the reader keeps or opens a row of a Komga source
- **THEN** the book goes through the download queue, as it does from the server's own browser

#### Scenario: Searching within a Komga source
- **WHEN** the library is narrowed to a Komga source and the reader types a term
- **THEN** the app offers to open that server's own browser

### Requirement: Komga progress synchronisation

The app SHALL synchronise reading progress with Komga in both directions, by the rules of
`reading-progress`.

#### Scenario: Progress pushed
- **WHEN** a user leaves the reader on a Komga book
- **THEN** the page is sent to the server, and a failed push is queued and retried on the next successful connection without an error being shown
- **AND** a book at its last page is sent as completed

#### Scenario: Progress pulled
- **WHEN** a Komga source refreshes
- **THEN** the progress recorded on other devices is merged into the local store by the conflict rules of `reading-progress`

#### Scenario: Marking read state
- **WHEN** a user marks a Komga book read or unread
- **THEN** the state is sent to Komga and shows in that server's own interface

### Requirement: Komga read lists and collections

The app SHALL list the read lists and the collections of a Komga server, labelled with the
source they belong to.

#### Scenario: Viewing read lists
- **WHEN** a user browses the read lists of a Komga source
- **THEN** each list shows its name and cover, and opening it lists its books in the server's order

#### Scenario: Viewing collections
- **WHEN** a user browses the collections of a Komga source
- **THEN** each collection shows its name and cover, and opening it lists its series

#### Scenario: A server without these routes
- **WHEN** the server answers 404 to a read list or collection route
- **THEN** the app says that this server cannot list them, at that screen, and reads no other failure as an old server
