# Tasks

Test first. A tick means the code exists and a check asserts it. It does not mean anyone
watched it work on a device.

## 1. Large screens (Android)

- [x] 1.1 `ReaderOrientationLockTest`: `systemHonoursOrientation(599)` is true, `600` and `840` are false. `feature/reader/.../ReaderControls.kt`.
- [x] 1.2 Draw the lock switch only when the rule says yes. `ReaderControls.kt`.
- [~] 1.3 Device check on an API 37 tablet: the menu has no lock switch; on a phone it has one.
  Seen (2026-12-19, API 36 phone emulator, smallest width 420 dp): the comic reader menu shows *Lock rotation*; with it on, changing the device rotation kept the window at 1080x2400. Not seen: an API 37 tablet (the menu with no lock switch) and the API 37 behaviour.

## 2. Kavita certificate trust (Android)

- [x] 2.1 `KavitaTrustTest`: a refused certificate becomes `KavitaError.Untrusted`; a pinned one connects. `core/kavita`.
- [x] 2.2 `KavitaClient` pins, `KavitaError.Untrusted`, `describeKavita` branch. `AppDependencies` sets `defaultPins`.
- [x] 2.3 `KavitaConnection` step and `trustCertificate()`; `KavitaSheet` warning. The step is a thin wrapper on the client rule that 2.1 asserts; no separate test, because it needs a `Context`.
- [x] 2.4 Remove `sources_kavita_system_trust` and its row (it said a system certificate is needed) in `values`, `values-de`, `values-es`, `values-fr`. Re-record the two sources-list snapshots.

## 3. Kavita certificate trust (iOS)

- [x] 3.1 `KavitaTrustTests`: a refusal maps to `KavitaError.untrusted`.
- [x] 3.2 `KavitaClient` delegate and `defaultPins`; `takeRefusal()` public; app sets `defaultPins`.
- [x] 3.3 `KavitaConnection` step and `trustCertificate()`; `KavitaSheet` warning; `describe` branch.
- [x] 3.4 Remove the Kavita system-trust string (four languages) and its row.
- [x] 3.5 Re-record the iOS snapshot `Catalogue10SourcesList` on a simulator: `pnpm snap:ios:record`. The row lost one line.
  Done 2026-12-19: recorded again after the KOReader sync form moved to one row; light, dark and largest looked at.

## 4. Close

- [ ] 4.1 Device check on both platforms against a Kavita server with a self-signed certificate.
- [ ] 4.2 Device check on API 37: a pinned private host connects with CT on.
- [x] 4.3 `RELEASE_NOTES.md` line in four languages (about 100 characters each).
- [x] 4.4 `pnpm spec:validate`, `pnpm spec:guard`, `pnpm lint`.
