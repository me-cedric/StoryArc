## ADDED Requirements

### Requirement: Look up and translate a selection

The app SHALL offer Look Up and Translate on a text selection in a reflowable publication and
in the text layer of a PDF. Each SHALL hand the selected text to the system's own dictionary or
translator. The app SHALL NOT show a dictionary or translation view of its own, SHALL NOT make
a network call for it, and SHALL NOT bundle a word list.

#### Scenario: Look up a word
- **WHEN** a user selects a word and chooses Look Up
- **THEN** the system dictionary opens with that word
- **AND** the selection menu has closed, so the dictionary has the screen to itself

#### Scenario: Translate a passage
- **WHEN** a user selects a passage and chooses Translate
- **THEN** the system translator opens with that passage

#### Scenario: No app handles the action
- **WHEN** the device has no app for the look-up or translate action
- **THEN** the system offers the apps that process text, so the choice stays with the reader
- **AND** if there are none, nothing happens and nothing is reported as an error

#### Scenario: The other selection actions
- **WHEN** a user selects text
- **THEN** highlight, note, copy and search-in-publication are still offered, beside Look Up and Translate
