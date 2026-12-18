# Tasks

Test first. A tick means the code exists and a check asserts it. It does not mean anyone
watched it work on a device.

## 1. Large screens (Android)

- [ ] 1.1 `ReaderOrientationLockTest`: `systemHonoursOrientation(599)` is true, `600` and `840` are false. `feature/reader/.../ReaderControls.kt`.
- [ ] 1.2 Draw the lock switch only when the rule says yes. `ReaderControls.kt`.
- [ ] 1.3 Device check on an API 37 tablet: the menu has no lock switch; on a phone it has one.

## 2. Kavita certificate trust (Android)

- [ ] 2.1 `KavitaTrustTest`: a refused certificate becomes `KavitaError.Untrusted`; a pinned one connects. `core/kavita`.
- [ ] 2.2 `KavitaClient` pins, `KavitaError.Untrusted`, `describeKavita` branch. `AppDependencies` sets `defaultPins`.
- [ ] 2.3 `KavitaConnection` step and `trustCertificate()`; `KavitaSheet` warning. Test the step change.
- [ ] 2.4 `sources_kavita_system_trust` in `values`, `values-de`, `values-es`, `values-fr`.

## 3. Kavita certificate trust (iOS)

- [ ] 3.1 `KavitaTrustTests`: a refusal maps to `KavitaError.untrusted`.
- [ ] 3.2 `KavitaClient` delegate and `defaultPins`; `takeRefusal()` public; app sets `defaultPins`.
- [ ] 3.3 `KavitaConnection` step and `trustCertificate()`; `KavitaSheet` warning; `describe` branch.
- [ ] 3.4 The Kavita system-trust string in four languages.

## 4. Close

- [ ] 4.1 Device check on both platforms against a Kavita server with a self-signed certificate.
- [ ] 4.2 Device check on API 37: a pinned private host connects with CT on.
- [ ] 4.3 `RELEASE_NOTES.md` line in four languages, if the Play text stays within 500 characters.
- [ ] 4.4 `pnpm spec:validate`, `pnpm spec:guard`, `pnpm lint`.
