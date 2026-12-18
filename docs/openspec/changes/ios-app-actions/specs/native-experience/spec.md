## ADDED Requirements

### Requirement: System actions

The app SHALL offer the reader's four common actions to the system's voice and search
surfaces, so each can be started without opening the app first. The actions are: continue the
publication in progress, resume the audiobook in progress, open the library, and open
downloads. Each action SHALL land where the matching home-screen quick action lands.

#### Scenario: Siri, Shortcuts and Spotlight on iOS
- **WHEN** the reader says a phrase for an action to Siri, picks it in Shortcuts, or finds it in Spotlight
- **THEN** the app opens and lands as the matching home-screen action does
- **AND** the phrases exist in English, French, German and Spanish
- **AND** the reader sets up nothing first

#### Scenario: Continue reading
- **WHEN** the reader starts the continue-reading action
- **THEN** the publication most recently read and not finished opens at its recorded position
- **AND** if there is none, the app lands on the library

#### Scenario: Resume the audiobook
- **WHEN** the reader starts the resume-the-audiobook action
- **THEN** the audiobook most recently played and not finished starts at its recorded position
- **AND** if there is none, the app lands on the library

#### Scenario: Android
- **WHEN** the reader asks the Assistant or the launcher for an action
- **THEN** Android offers continue reading, the library and downloads as launcher shortcuts
- **AND** Android has no resume-the-audiobook action until a later change adds one
