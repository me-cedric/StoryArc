# Design

## Kavita certificate trust

Reuse the OPDS code. No new trust rule.

### Android

- `KavitaClient` gets `pins: CertificatePins`. Its default is a companion value,
  `KavitaClient.defaultPins`, which `AppDependencies` sets to the app's one pin set. About 25
  call sites build a client with one argument; this keeps them unchanged. A default that is
  never set is an empty set, so a test or a stray client pins nothing.
- `attempt` calls `OpdsTrust.install(connection, pins)` when the connection is
  `HttpsURLConnection`. On `SSLHandshakeException` with a recorded refusal it throws
  `KavitaError.Untrusted(certificate)`. Any other failure is unchanged.
- `KavitaConnection` takes `pins` and `pinStore`, gets `Step.Untrusted` and
  `trustCertificate()`, like `CatalogueConnection`. `KavitaSheet` shows the existing
  `CatalogueCertificateWarning`, made `internal`.
- `describeKavita` gets one branch for the new error, so the `when` stays exhaustive.

### iOS

- `KavitaClient` builds its session with `OpdsTrustDelegate(pins:)`. That delegate also applies
  the redirect rule, so `OpdsRedirectDelegate` is not needed there.
- `KavitaClient.defaultPins` is a static that the app sets once at launch to
  `CertificatePins.app`. `Kavita` cannot see `CertificatePins.app` (it is in `LibraryFeature`,
  and `Persistence` depends on `Kavita`), so the app hands it in.
- `OpdsTrustDelegate.takeRefusal()` is `internal` to `Catalogue`. It becomes `public`.
- `send` maps a `URLError` with a recorded refusal to `KavitaError.untrusted(certificate)`.
- `KavitaConnection` gets `.untrusted`, `trustCertificate()`, `pins` and `pinStore`. `KavitaSheet`
  shows the existing certificate warning view.

### Strings

`sources_kavita_system_trust` and its iOS twin say a system certificate is needed. They change
to say the reader can pin a private certificate. Four languages on each platform.

## Certificate transparency

No config change. `PinAwareTrustManager` calls the platform manager, which holds the CT check,
and catches any `CertificateException` into the pin branch. The failure class does not matter to
it. Source: Android security-config page, "Certificate transparency" and "Customize trusted
CAs". A device check on API 37 stays an open task.

## Rotation lock on large screens

- `fun systemHonoursOrientation(smallestWidthDp: Int): Boolean = smallestWidthDp < 600` in
  `ReaderControls.kt`, next to the switch. A pure function, so a unit test can call it.
- The switch row reads `LocalConfiguration.current.smallestScreenWidthDp` and draws only when
  the function says yes. A foldable that opens recomposes with the new value.
- `OrientationLockEffect` is not changed. A saved "locked" state on a large screen does no
  harm, because the system ignores the request.
- Hide, not state. A disabled switch with a reason is more code and gives the reader nothing
  to do.
