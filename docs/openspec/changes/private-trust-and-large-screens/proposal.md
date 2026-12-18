# Private certificates for Kavita, and the rotation lock on large screens

## Why

Three points came from the improvement list of 2026-12-18. Each was checked against the
source first.

**1. A Kavita server with a private certificate cannot be added.** An OPDS catalogue behind a
self-signed or private-CA certificate gets a dialog that shows the fingerprint and offers a
pin (`OpdsTrust.kt`, `OpdsTrust.swift`). The Kavita client has no such flow on either
platform:

- iOS: `KavitaClient.init` builds its `URLSession` with `OpdsRedirectDelegate`, which has no
  trust method (`Sources/Kavita/KavitaClient.swift`, line 56). Its doc comment says Kavita
  "needs a certificate the system already trusts".
- Android: `KavitaClient.attempt` opens a plain `HttpURLConnection` and never calls
  `OpdsTrust.install` (`core/kavita/.../KavitaClient.kt`, line 582).
- Both sources screens print the same fact: `sources_kavita_system_trust`.

A reader who runs Kavita at home with a private CA must today use the OPDS source, which
loses the Kavita features.

**2. Android 17 certificate transparency (CT).** An app that targets API 37 has CT on by
default. The Android documentation (security-config, "Certificate transparency") says CT is
checked inside the platform trust manager, and is off for domains that use custom trust
anchors. Result for this app: no change is needed.

- `OpdsTrust.PinAwareTrustManager` calls the platform manager first and catches any
  `CertificateException`. A private certificate already fails there, because its root is not a
  system anchor. A public certificate that fails CT fails there too.
- Both failures go to the same branch, which accepts the certificate only when the reader
  pinned its fingerprint for that host.
- So a pinned private host is accepted whatever CT says, and a public host stays under the
  default. `network_security_config.xml` is not changed.

**3. The rotation lock does nothing on a large screen.** For an app that targets API 37 the
system ignores an orientation request when the smallest width is 600 dp or more
(Android 17 behaviour changes, "ignore orientation, resizability, and aspect ratio
constraints"; the opt-out is gone at API 37). `OrientationLockEffect` in
`ReaderPagerEffects.kt` still sets `requestedOrientation`, and the reader menu still shows
the "Lock rotation" switch (`ReaderControls.kt`). The switch promises a lock that the system
ignores. `targetSdk` is 37 (`app/build.gradle.kts`, line 26).

## What changes

- Kavita connections use the same certificate rule as OPDS on both platforms. An untrusted
  certificate shows its fingerprint and a warning, then offers to pin that one certificate for
  that one host. The pin store is the one OPDS already uses.
- The Kavita sources text no longer says a system certificate is needed.
- On Android, the reader menu hides "Lock rotation" when the smallest screen width is 600 dp
  or more.

## Capabilities

- `kavita-server`: new requirement, Kavita certificate trust.
- `comic-reader`: new requirement, rotation lock only where it works.

## Non-goals

- No user CA is trusted app-wide. `network_security_config.xml` keeps `system` anchors only.
- No change to the certificate transparency setting.
- No pin for a host the reader did not see a fingerprint for.
- The iOS reader lock is not changed. The large-screen rule is an Android 17 platform rule.
