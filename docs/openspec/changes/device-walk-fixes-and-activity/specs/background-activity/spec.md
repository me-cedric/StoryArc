## ADDED Requirements

### Requirement: An activity indicator on the main pages

The app SHALL show, on Home, Library and Downloads, whether it is doing work in the
background, and SHALL open a list of that work from the indicator. The indicator SHALL show
one line for the job that matters most, and SHALL be absent when nothing is running.

#### Scenario: Work is running
- **WHEN** at least one background job is running
- **THEN** every main page shows one indicator, in the same place on each page
- **AND** the indicator names the job that matters most and its step
- **AND** it states a percentage or a count only when the job knows its total

#### Scenario: Nothing is running
- **WHEN** no job is running and no job has failed
- **THEN** no indicator is drawn, and no space is held for it

#### Scenario: Several jobs at once
- **WHEN** more than one job is running
- **THEN** the indicator shows the job that matters most and how many others are running
- **AND** the order of importance is: a comic or book being fetched for the reader to open, then a source read, then a library sync, then downloads, then a progress report that is waiting
- **AND** opening the indicator lists every job with its name, its step and its progress

#### Scenario: A job fails
- **WHEN** a job ends in failure
- **THEN** its row stays in the list, and the indicator shows that something needs attention
- **AND** the row says what failed in plain words and offers Try again where trying again can help
- **AND** an unreachable server is drawn in grey and is not drawn as an error, because offline is a normal state

#### Scenario: The reader is offline
- **WHEN** the device has no connection
- **THEN** a job that needs the network waits and says that it is waiting, and does not fail
- **AND** reading a publication kept on the device is never blocked by the indicator or by a job

### Requirement: Jobs the indicator reports

The activity list SHALL report these jobs: the read of a source, a library sync to a sync
place, the fetch of a publication that the reader asked to open, a download, and a reading
position that is waiting to be sent to a server.

#### Scenario: A source read
- **WHEN** a source is being read, whether the reader asked for it, the retry schedule started it, or the source was just saved
- **THEN** the list shows a row named for the source, with the step it is on
- **AND** the row states how many titles have arrived so far when the source reports them

#### Scenario: A library sync
- **WHEN** the library sync to a sync place is running
- **THEN** the list shows a row named for the place, and the row ends as done, waiting or failed

#### Scenario: A publication fetched to be opened
- **WHEN** the reader opens a publication that is not on the device
- **THEN** the list shows a row named for the publication with the bytes received and, when the server states a size, a percentage
- **AND** the row leaves the list when the reader opens the publication or the fetch fails

#### Scenario: A download
- **WHEN** a download is queued or running
- **THEN** the list shows it as one row that stands for the whole queue, with how many are done of how many
- **AND** a row for one download is not repeated here, because the Downloads destination lists each of them

#### Scenario: A position waiting to be sent
- **WHEN** a reading position could not be sent to its server and is held for the next connection
- **THEN** the list shows a row that states how many positions are waiting
- **AND** the row leaves the list when the positions are sent

### Requirement: A saved source starts a visible read

Saving a source that has a server SHALL start its first read at once. The read SHALL appear in
the activity list while it runs, and a read that fails SHALL be tried again without the reader
opening Settings.

#### Scenario: A server is saved
- **WHEN** the reader saves a Kavita, Komga, Audiobookshelf, catalogue or share source
- **THEN** the first read starts without a further action
- **AND** the activity list shows it from the moment the sheet closes
- **AND** the titles appear on the shelf as the read delivers them, and the row ends as done

#### Scenario: The first read fails
- **WHEN** the first read of a saved source ends without an answer
- **THEN** the app tries it again on the retry schedule that `sources` defines for an unreachable source
- **AND** the row states that the app will try again and when, and offers Try again now
- **AND** the source is never left reading as loading for ever when nothing is running

#### Scenario: Some series cannot be read
- **WHEN** a read delivers most of a server's series and the server fails on some of them
- **THEN** the row says that some series were skipped and how many
- **AND** Try again reads only the skipped ones

#### Scenario: The server is not answering
- **WHEN** the server does not answer at all
- **THEN** the row is grey, says that the server is not answering, and keeps its retry
- **AND** the library stays browsable, with whatever it already held
