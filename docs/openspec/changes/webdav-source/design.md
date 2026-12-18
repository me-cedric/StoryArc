# Design

## A second transport, not a new source kind

A WebDAV folder is a place with folders and files, a read-only walk, ranged reads and a
download. That is a network share. A new `SourceKind` would add a case to every exhaustive
`switch` and `when` on both platforms (about 20 places each) and a fifth row in four languages
for "kinds of source". A transport of the existing kind adds one branch where an address is
read.

The transport is told by the locator of the source. `smb://...` is SMB. `http://...` and
`https://...` is WebDAV. Nothing else is stored: the user name is in the locator as for SMB
(`https://user@host/dav/comics`), the password is in the secure store under
`credentialReference`.

`SmbLocator.parse` returns null for an `http(s)` locator, so `SmbPage.of` keeps answering for
SMB only. A new `WebDavPage.of` answers for the other. `ServerLibrary`, `SourceHealth` and the
add menu each ask both.

## Streaming and download need no new code

The file identity of a row is its `https` address. `SourceRangeTransport` already sends the
credential of the one source whose locator has the same origin, and `OpdsClient.download` does
the same. A WebDAV file is therefore streamed and downloaded by code that exists. Both refuse a
step down from `https` to `http`.

## What is new, on each platform

- Address: parse and normalise the typed address, split a user name out of it, and decide the
  Basic rule. `WebDavAddress` (Android, `core:catalogue`) and `WebDavAddress` (iOS, `Catalogue`).
- Listing: one `PROPFIND`, `Depth: 1`, body asking for `resourcetype`, `getcontentlength` and
  `displayname`. The parser reads `href`, the `collection` marker and the length. It refuses a
  DTD, caps the answer at 4 MiB and the entries at 5000, and drops the folder's own entry and
  any `href` outside the requested origin.
- Client: `WebDavClient.list(path)`. Errors: unreachable, not found (404), unauthorised (401,
  403), not WebDAV (not 207), refused (Basic over clear text, a hostile answer), untrusted
  certificate (carries the certificate for the pin flow).
- Walk: `SmbContributor` already walks with a `list` closure. Its row builder takes the file
  address from a closure too, so one walk serves both transports.
- Health: the probe lists the root. Only 401 and 403 are `Unauthorized`; everything else is
  `Unreachable`, which is grey.
- Add flow: one sheet with address, user name and password. It lists the folder before saving
  and shows the certificate prompt when needed. The address names the library root, so there
  is no folder picker in this change. The library walk lists the folders below it.

## Android

`HttpURLConnection` rejects the method name `PROPFIND`: its `requestMethod` setter throws
`ProtocolException` for any name outside GET, POST, HEAD, OPTIONS, PUT, DELETE and TRACE.
`WebDavTrustTest` asserts this, so the reason is checked and not remembered. `HttpSource` and
`OpdsClient` are built on `HttpURLConnection` and send GET only, so neither can send it either.
The app has no HTTP library, and one dependency for one request is not worth it. The
client writes one HTTP/1.1 request on a socket (`SSLSocket` for `https`, with the same
`PinAwareTrustManager` as `OpdsTrust`, and endpoint identification on), reads the status line,
the headers and a body of `Content-Length` or chunked, and closes. `Connection: close`, no
redirects followed, no keep-alive. About 120 lines, and the only place such a request is made.
Parser: `XmlPullParser`, with `refusingDocType()` that `OpdsAtom` already uses.

## iOS

`URLSession` accepts `httpMethod = "PROPFIND"`. The certificate rule is `OpdsTrustDelegate`.
Parser: `XMLParser` with `shouldResolveExternalEntities = false`, after a byte scan that refuses
`<!DOCTYPE` and `<!ENTITY`, so that internal entity expansion cannot happen either. The answer
is read to a cap through `URLSession.bytes`.

## The Basic rule

Basic sends the password in clear on every request. Allowed: `https`; `http` when the host is
`localhost`, a name ending in `.local`, a name with no dot, or a private or link-local IP
literal. This is the set iOS App Transport Security already allows for `http`
(`NSAllowsLocalNetworking`). Android's network security config permits all cleartext, so the
rule is applied in code on both platforms, and the sheet names the reason when it refuses. A
user name with no password still counts as credentials. A guest address (no user name) over
`http` is allowed anywhere, as an OPDS feed is today.

## Fixtures

`scripts/webdav-server.mjs` serves a corpus folder on port 4450 (`PROPFIND`, ranged `GET`,
optional Basic). Port 4450 is added to the fixture table in `AGENTS.md` section 7. Unit tests
do not need it: each platform tests against an in-process server.

## Privacy

Data leaves the device only to the address the reader typed. The password goes to the secure
store and is never in the locator, a log or a diagnostic. AGENTS.md section 2 holds.
