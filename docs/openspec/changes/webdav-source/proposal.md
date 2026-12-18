# WebDAV as a way to reach a network share

## Why

Many NAS devices, Nextcloud and rclone serve files over WebDAV. Some readers have no SMB.
Android has no system WebDAV provider. iOS reaches WebDAV only when the vendor app installs a
File Provider. A reader of such a server cannot add it to StoryArc today.

Checked against the source first. Nothing is built: a search of both apps, the scripts and the
specs for `webdav` and `propfind` finds only two prose mentions (a proposal and a design note).
What exists and is reused:

- Ranged HTTP reads: `HttpSource` and `SourceRangeTransport` on Android, the same on iOS. They
  already attach the credential of the source whose origin matches, refuse a step down from
  `https` to `http`, and apply the certificate pins.
- Downloads of an `http(s)` address through `OpdsClient`.
- The private certificate pin flow: `OpdsTrust`, `CertificatePins`, `UntrustedCertificate`.
- The bounded folder walk that a share gets in the library (`SmbContributor`).

What is missing: a PROPFIND listing, its XML parse, the add flow, and the health probe.

## What changes

- A reader adds a WebDAV folder by its address, with an optional user name and password, and
  reads from it as from an SMB share: browse, stream, download, library rows.
- A listing is one `PROPFIND` with `Depth: 1` per folder. The multistatus answer is untrusted
  input: parsed with a size cap, an entry cap, no DTD and no external entities.
- Basic authentication travels only over `https`, or over `http` to a host on the local
  network. Any other `http` host is refused before a request is sent, and the sheet says why.
- A server with a certificate that the system does not trust takes the existing pin flow.
- An unreachable server is grey, as for every other source.

## Capabilities

- `network-share`: one new requirement, *WebDAV transport*, with its scenarios.

## Non-goals

- Writing, deleting or moving files on the server. Read only.
- Digest, NTLM or Bearer authentication. Basic only.
- Progress sync to a WebDAV server. A folder on WebDAV holds no position, as for SMB.
- Discovery of WebDAV servers on the network.
- A new source kind. See `design.md`.

## Other platform

Both apps in this change. Desktop clients have no source browsing yet and are not in scope.
