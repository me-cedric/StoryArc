# iOS app actions

**Platforms: iOS.** Android needs no code change.

## Why

Android offers the reader three actions outside the app: continue the publication in
progress, open the library, open downloads. The launcher and the Assistant list them as
shortcuts. iOS offers the same three on the home-screen icon only. Siri, Shortcuts and
Spotlight cannot start them, because the app declares no App Intent.

## What changes

- iOS declares App Intents for continue reading, resume the audiobook, open the library
  and open downloads.
- iOS declares App Shortcuts with spoken phrases in English, French, German and Spanish.
  The system then lists them in Siri, Shortcuts and Spotlight with no set-up by the reader.
- Each intent lands where the matching home-screen action already lands. No new
  navigation path.

## Capabilities

### Modified Capabilities

- `native-experience`: a new requirement, *System actions*.

## Non-goals

- No intent that takes a parameter, such as "open this book". A parameter needs an entity
  index of the library. That is a separate change.
- No Android change. Android has no "resume the audiobook" action. This change reports
  that gap and does not build it.
- No donation of past intents to the system.
