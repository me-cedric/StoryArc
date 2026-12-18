## ADDED Requirements

### Requirement: E-ink screen setting

The Android app SHALL offer one setting, off by default, for a reader on an e-ink screen.

#### Scenario: Setting is on
- **WHEN** the e-ink setting is on
- **THEN** a page turn happens with no animation
- **AND** Curl and Fast fade are listed as unavailable with the reason named
- **AND** the stored transition choice is not overwritten

#### Scenario: Reader chrome
- **WHEN** the e-ink setting is on and the reader controls appear or disappear
- **THEN** they do so with no fade

#### Scenario: Reading theme
- **WHEN** the e-ink setting is on and an EPUB opens
- **THEN** the reader uses the high-contrast Bold theme, with no grey text
- **AND** the theme stored for the shelf is not overwritten

#### Scenario: Setting turned off
- **WHEN** the e-ink setting is turned off
- **THEN** the previously chosen transition and theme apply again

#### Scenario: No device detection
- **WHEN** the app runs on any device
- **THEN** the setting stays off until the reader turns it on
