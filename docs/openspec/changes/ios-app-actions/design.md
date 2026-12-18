# Design

## iOS

- `App/StoryArcShortcuts.swift` holds four `AppIntent` types and one `AppShortcutsProvider`.
  Each intent has `openAppWhenRun = true`. Its `perform()` files a request in
  `QuickActionInbox.shared`, the inbox that the home-screen menu and the widget already use.
  No new navigation path.
- `QuickActionRequest` gains one case, `latest(audiobook: Bool)`. An intent cannot name a
  publication, so the request asks for the most recent one. `QuickActions.latest(in:audiobook:)`
  picks it from `LibraryModel.continueReading`, which is already ordered most recent first.
  The function is pure, so a host test covers it.
- `ReadingContinuity` resolves `latest` with the same bounded wait that it uses for an
  identifier. On a cold launch the library lists nothing for a moment. When the wait ends with
  no match, it lands on the library, as for an identifier it cannot place.
- `openNext` already sends an audiobook to the player at its stored position.
- Intent titles go in `App/Resources/Localizable.xcstrings`. The spoken phrases go in
  `App/Resources/AppShortcuts.xcstrings`, keyed by the phrase with `${applicationName}`.
  Both carry en, fr, de and es.

## Android

No change. `AppIntents.kt` and `HomeScreenActions` offer continue, library and downloads.
The "resume the audiobook" action has no Android counterpart. It is reported, not built.

## Check

- Host: a test for `QuickActions.latest(in:audiobook:)`, one for the request, and a wiring
  test that the four intents, the provider and every string exist in four languages.
- Device (open task): Siri, Shortcuts and Spotlight list and run the four actions.
