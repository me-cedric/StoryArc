## ADDED Requirements

### Requirement: A server's shelves reach the home surface by themselves

A server's collections and reading lists SHALL appear on the home surface after the app has
read that server, without the reader opening the shelves screen first. The home surface
SHALL still not contact any server.

#### Scenario: A server is saved
- **WHEN** the reader saves a Kavita server that holds collections or reading lists
- **THEN** after the first read of that server, the home surface lists them in its Collections and Reading lists shelves
- **AND** the reader did not open the shelves screen

#### Scenario: A later read
- **WHEN** the app reads a server again, on a refresh, on the retry schedule or on returning to the foreground
- **THEN** the shelves it holds for that server are replaced by what the server now says
- **AND** a shelf deleted on the server leaves the home surface

#### Scenario: The server does not answer
- **WHEN** a read of the server fails or the server does not answer
- **THEN** the shelves last remembered for that server stay on the home surface
- **AND** a server that answered with no shelves is different from a server that did not answer, and only the first empties its shelves

#### Scenario: The home surface offline
- **WHEN** the device is offline and the home surface is shown
- **THEN** it draws the same shelves in the same order as when the sources are up, from what was remembered

### Requirement: Shelves are visible, not hidden in a menu

The app SHALL offer the shelves screen as a visible place in the Library destination, and SHALL
offer it from the home surface when the reader has at least one shelf of any kind.

#### Scenario: Shelves in the Library destination
- **WHEN** the reader is in the Library destination on a window that has no sidebar
- **THEN** Shelves is one visible choice beside the library's own views, and not only an entry in an overflow menu
- **AND** on a window with a sidebar, Shelves stays in the sidebar

#### Scenario: Shelves from the home surface
- **WHEN** the reader has a collection or a reading list, local or on a server
- **THEN** the heading of each home shelf leads to the shelves screen at that shelf's kind

#### Scenario: A reader with a server and no shelves
- **WHEN** the reader has a Kavita server and neither the server nor the device holds a shelf
- **THEN** the shelves screen says that no shelves exist and offers New
- **AND** the home surface still draws no shelf heading
