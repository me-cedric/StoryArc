## ADDED Requirements

### Requirement: Rotation lock only where it works

The Android reader SHALL offer the rotation lock only on a screen where the system honours an
orientation request. On a screen with a smallest width of 600 dp or more, the system ignores
the request, so the reader SHALL NOT show the control.

#### Scenario: Phone
- **WHEN** the smallest screen width is under 600 dp
- **THEN** the reader menu shows the rotation lock

#### Scenario: Large screen
- **WHEN** the smallest screen width is 600 dp or more
- **THEN** the reader menu does not show the rotation lock
- **AND** the reader does not promise a lock that the system ignores

#### Scenario: Window changes size class
- **WHEN** a foldable opens or closes while the reader is open
- **THEN** the control appears or disappears to match the new screen
