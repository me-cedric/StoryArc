## ADDED Requirements

### Requirement: Page streaming

The app SHALL read a comic page by page from a catalogue that offers OPDS-PSE page streaming,
with no download of the whole publication. An entry offers page streaming when it has a link
with the relation `http://vaemendis.net/opds-pse/stream`, a page count in `pse:count`, and a
template that holds the `{pageNumber}` placeholder. The template MAY hold `{maxWidth}`.

#### Scenario: Entry with a stream link
- **WHEN** a feed entry carries a valid stream link
- **THEN** the entry detail offers an action to read it without downloading, beside the actions it already has
- **AND** an entry whose only offer is the stream link is not shown as unreadable

#### Scenario: Stream link that is not usable
- **WHEN** the stream link has no `{pageNumber}` in its template, a count below one, or an address that is not `http` or `https`
- **THEN** the app ignores the link and treats the entry as if it had none

#### Scenario: Reading a page
- **WHEN** the reader shows page N of a streamed comic
- **THEN** the app requests that page alone, with `{pageNumber}` set to N counted from zero and `{maxWidth}` set to a width the screen needs
- **AND** the page is shown by the same reader as a page of an archive

#### Scenario: Credential, pins and origin
- **WHEN** the app requests a page
- **THEN** it sends the credential of the configured source only if the page address has that source's origin
- **AND** it trusts only the certificates the system trusts and the ones the reader pinned for that host
- **AND** it does not follow a step down from `https` to `http`, and it does not request an address that is not `http` or `https`

#### Scenario: A page response that cannot be trusted
- **WHEN** a page response is not a success, is larger than the app's page limit, or does not decode as an image
- **THEN** the reader shows the placeholder for that page and the other pages stay readable
- **AND** the app does not allocate memory from a length the server states

#### Scenario: Position
- **WHEN** the reader leaves a streamed comic
- **THEN** the position is saved on the device by the rule in [`reading-progress`](../reading-progress/spec.md)
- **AND** it is not sent to the catalogue

#### Scenario: Offline
- **WHEN** the catalogue cannot be reached while the reader reads a streamed comic
- **THEN** the pages already shown stay readable and each page that cannot be fetched shows its placeholder
