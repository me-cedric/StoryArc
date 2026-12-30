## ADDED Requirements

### Requirement: A source's actions are one grouped list

The detail screen of a source SHALL offer its actions as one grouped list of rows, with the
destructive action last, alone and in the destructive style, and with a confirmation before
anything is deleted.

#### Scenario: The detail screen of a server source
- **WHEN** the reader opens the detail screen of a server source
- **THEN** Browse, Test connection, Refresh and Free up space are rows of one group, each with a clear tap area and a label that names the action
- **AND** Browse is drawn first, as the way into the source's own contents
- **AND** Remove is a separate row after them, in the destructive style, and asks for confirmation

#### Scenario: A source that cannot be browsed
- **WHEN** a source kind has no browser of its own
- **THEN** its detail screen has no Browse row and no empty space where it would be

#### Scenario: Largest text size
- **WHEN** the system text size is at its largest
- **THEN** every row stays reachable by scrolling, no label is cut, and each row keeps a tap target of at least 48 dp on Android and 44 pt on iOS

#### Scenario: The source is not answering
- **WHEN** the source is not answering
- **THEN** the rows that need the server are still offered, and the screen states the state in grey and not as an error

### Requirement: The KOReader sync server is a place to sync to, not a library

The sources screen SHALL offer the KOReader sync server inside its Sync section, beside the
other places a reader can sync to, and SHALL NOT draw it as a section of its own below the
libraries or in the menu that adds a library. A KOReader sync server keeps reading positions
only and holds no publication.

#### Scenario: The sources screen on iOS
- **WHEN** the reader opens the screen that lists their libraries
- **THEN** the KOReader sync row is one of the rows of the Sync section
- **AND** no row for it follows the libraries or their footnote
- **AND** "Add a library" does not list it

#### Scenario: The sources screen on Android
- **WHEN** the reader opens the same screen on Android
- **THEN** the KOReader sync rows follow the Sync rows directly, above the list of libraries
