## ADDED Requirements

### Requirement: WebDAV transport

The app SHALL read a network share over WebDAV as an alternative to SMB. A reader SHALL add it
with an `http` or `https` address, and an optional user name and password. The app SHALL list a
folder with one `PROPFIND` request of `Depth: 1`, SHALL read files with ranged `GET` requests,
and SHALL treat the server's answer as untrusted input. The app SHALL NOT write to the server.

#### Scenario: Adding a WebDAV folder
- **WHEN** a user enters an address and credentials for a WebDAV folder
- **THEN** the app lists the folder before saving, and reports success or the specific failure: host unreachable, folder not found, authentication rejected, or not a WebDAV server
- **AND** the address names the folder that becomes the library root, and the library lists the folders below it

#### Scenario: Reading from a WebDAV folder
- **WHEN** a user opens a publication that sits on a WebDAV folder
- **THEN** the app reads only the parts of the archive that it needs, with ranged requests
- **AND** the publication can also be downloaded for offline reading

#### Scenario: Basic authentication over a clear connection
- **WHEN** an address starts with `http` and names a host that is not on the local network, and a user name is entered
- **THEN** the app refuses to send the credentials, and states that the password would travel unencrypted
- **AND** an `https` address, or an `http` address on the local network, is accepted

#### Scenario: A certificate that the system does not trust
- **WHEN** an `https` server presents a certificate that the system does not trust
- **THEN** the app shows the fingerprint and offers to pin that one certificate, as for an OPDS catalogue
- **AND** a pinned certificate is used for that host only

#### Scenario: A hostile answer
- **WHEN** a server answers a listing with a document type declaration, an external entity, or more than the allowed size or number of entries
- **THEN** the app refuses the answer, reads no file or address named in it, and treats the folder as not listable
- **AND** the app does not crash or exhaust memory

#### Scenario: The server is unreachable
- **WHEN** a WebDAV server does not answer
- **THEN** the source is marked unreachable and drawn grey, not red
- **AND** only a rejected password marks the source as needing the user's attention
