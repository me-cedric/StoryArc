## ADDED Requirements

### Requirement: Progress outside the app

The app SHALL show the progress of the download queue outside the app while any download is
in flight, in the system's own place for it: on iOS the lock screen and the Dynamic Island, on
Android a promoted ongoing notification where the system has one and the ongoing notification
otherwise.

#### Scenario: A download is under way
- **WHEN** the queue takes work and the reader leaves the app
- **THEN** one surface shows how many titles are in flight and how far their bytes have come
- **AND** the bar moves as bytes arrive

#### Scenario: Sizes are not known
- **WHEN** no download in flight has a stated size
- **THEN** the surface shows the count and a bar with no fill level, and states no percentage

#### Scenario: The queue empties
- **WHEN** the last download finishes, fails for good or is cancelled
- **THEN** the surface goes away with the queue, and nothing stays on the lock screen

#### Scenario: A source cannot be reached
- **WHEN** every download in the queue waits because its source is unreachable or the connection does not allow it
- **THEN** on iOS the surface states the wait in a neutral grey, never in red, and the queue stays intact
- **AND** on Android the surface goes away while nothing runs, and returns when a download runs again

#### Scenario: The system surface is off
- **WHEN** the reader has turned off Live Activities or notifications for the app
- **THEN** the downloads run as before and the app asks for nothing

#### Scenario: Nothing leaves the device
- **WHEN** the surface is updated
- **THEN** the update is made on the device and no analytics event or push message is sent
