# Tasks

A tick means the code exists and a host check asserts it. It does not mean anyone saw Siri run it.

## 1. Core

- [x] 1.1 Test first: `QuickActions.latest(in:audiobook:)` returns the first publication, the first audio publication, and `nil` for an empty list or no audio. File: `apps/ios/Packages/StoryArcKit/Tests/StoryArcCoreTests/QuickActionsTests.swift`.
- [x] 1.2 Add `QuickActionRequest.latest(audiobook:)` and `QuickActions.latest(in:audiobook:)` in `QuickActions.swift`. Run `pnpm test:ios:host`.

## 2. iOS app

- [x] 2.1 Test first: wiring test that `StoryArcShortcuts.swift` declares the four intents and the provider, and that each title and phrase has en, fr, de and es. File: `QuickActionWiringTests.swift`.
- [x] 2.2 `ReadingContinuity` and `show(_:)` handle `latest`. Files: `ReadingContinuity.swift`, `StoryArcAppActions.swift`.
- [x] 2.3 `App/StoryArcShortcuts.swift`, `App/Resources/AppShortcuts.xcstrings`, the intent titles in `Localizable.xcstrings`. Run `pnpm build:ios`, `pnpm build:ios:tests`, `pnpm lint:ios`.

## 3. Release notes and gates

- [x] 3.1 One line in `RELEASE_NOTES.md`, four languages, if the Play text stays under 500 characters.
- [x] 3.2 `pnpm lint`, `pnpm spec:validate`, `pnpm spec:guard`.

## 4. On a device

- [~] 4.1 Siri, Shortcuts and Spotlight list the four actions and run each one, on a device with a book in progress and on one with none. Needs a simulator or a device.
  Seen (2026-12-19, iPhone 17 Pro simulator, iOS 27.0): the Shortcuts app lists the four actions, and Continue reading opens the book in progress. Not seen: Siri, Spotlight, the other three actions, a device with no book.
- [ ] 4.2 Each phrase works in en, fr, de and es.

## Follow-up for another change

- Android has no "resume the audiobook" action. Not built here.
