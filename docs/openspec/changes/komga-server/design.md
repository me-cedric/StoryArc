# Design

Built against Komga's published OpenAPI document (v1.30.2) and a mock server, not a live
Komga. The first reader to point this at a real server should expect to correct something.
The mock (`scripts/komga-server.mjs`, port 5003) is where a correction is recorded.

## A new source kind, with its own client

Komga is not a share and not an OPDS feed: it has libraries, series, books, read lists and
progress. It gets a `SourceKind` of its own, `komgaServer`, as Kavita has `kavitaServer`.
The kind adds a case to every exhaustive `switch` and `when` on both platforms. That wiring
is piece 3 of the build order and is not in the client commit.

The client is a new module on each platform: `core:komga` (Android) and the `Komga` target of
`StoryArcKit` (iOS). It follows `KavitaClient`: an address, a client, wire types, one error
type. It shares no code with Kavita, because the two servers share no route or type.

## Authentication

Komga takes either an API key in the header `X-API-Key`, or Basic authentication. No token is
minted: an API key creates no session, so there is nothing to renew and no retry on 401. A 401
or a 403 is `unauthorized`. The address holds the secret and, for Basic, a user name. With a
user name the secret is a password.

`KomgaAddress.refusesClearTextCredentials` reuses the rule of WebDAV: `http` to a host that is
not on the local network is refused before any request is sent. The address type calls
`WebDavAddress` for the host test, so there is one list of local hosts.

## Transport rules, both platforms

- The certificate pin (`OpdsTrust`, `CertificatePins`) is installed before the connection
  opens, so a request body is never written to an untrusted peer.
- A redirect is not followed. A 3xx is an error. A credential header is not carried to
  another origin by the platform.
- Only `http` and `https` are accepted.
- Every response body is bounded: 32 MiB for JSON and images. A book file is not read by the
  client. The download queue fetches it with `authorization()`, as for Kavita.
- Timeouts are 20 seconds. A failed request is a thrown `KomgaError`, never a crash.
- The secret is never in a URL. Komga takes it in a header on every route, including images.
  Covers are fetched through the client for that reason.

## Android: a socket client

`HttpURLConnection` throws `ProtocolException` for the method `PATCH`, which the progress
route requires. So the client sends its requests on a socket, as `WebDavClient` does for
`PROPFIND`. `RawHttp` in `core:catalogue` is that transport made general: method, headers,
body, bounded answer, chunked or sized or closed, pin-aware TLS. `WebDavClient` is left as it
is. Making it use `RawHttp` is a follow-up that removes about 120 duplicated lines.

iOS uses `URLSession` with a delegate that refuses redirects.

## Routes

| Use | Request |
| --- | --- |
| Who the key is | `GET /api/v2/users/me` |
| Libraries | `GET /api/v1/libraries` |
| Series of a library | `GET /api/v1/series?library_id=<id>&page=<n>&size=<n>&sort=metadata.titleSort` |
| One series | `GET /api/v1/series/<id>` |
| Books of a series | `GET /api/v1/series/<id>/books?page=<n>&size=<n>&sort=metadata.numberSort` |
| A book file | `GET /api/v1/books/<id>/file` |
| Covers | `GET /api/v1/series/<id>/thumbnail`, `/books/<id>/thumbnail`, `/readlists/<id>/thumbnail`, `/collections/<id>/thumbnail` |
| Write progress | `PATCH /api/v1/books/<id>/read-progress` with `{"page":n,"completed":b}` |
| Mark unread | `DELETE /api/v1/books/<id>/read-progress` |
| Read lists | `GET /api/v1/readlists?page=`, `GET /api/v1/readlists/<id>/books?page=` |
| Collections | `GET /api/v1/collections?page=`, `GET /api/v1/collections/<id>/series?page=` |

`GET /api/v1/series` and `GET /api/v1/series/<id>/books` are marked deprecated in the OpenAPI
document (the second since 1.19.0) in favour of `POST` list routes with a condition body.
They stay until the next major version. The client uses them because their query form is
documented in full. When a major version removes them, the answer is 404, which the screen
reads as a server this app cannot use. `shortcut`: move to the `POST` routes then.

Komga pages lists with Spring's `Page`: `content`, `number` (zero-based), `last`,
`totalElements`. The client asks for 50 an answer and reads `last`.

## Progress

Komga stores `readProgress.page` (counted from 1) and `completed`. The mapping to the app's
position is the one `KavitaExchange` makes for a paged book. A reflowable book has no page on
Komga that matches an app position, so for it the app pushes only `completed` and pulls only
`completed`. The conflict rules are those of `reading-progress`; this change adds no rule.
`KomgaProgressStore` and its queue mirror `KavitaProgressStore` and `KavitaSync`.

## Not decided here

Page streaming from `/books/<id>/pages/<n>`, Komga's `progression` route for EPUB, and the
`POST` list routes are separate changes.
