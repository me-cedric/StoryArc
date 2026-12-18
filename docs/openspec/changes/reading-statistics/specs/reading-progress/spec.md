## ADDED Requirements

### Requirement: Reading statistics

The app SHALL show the reader the time read, the number of publications finished in the
current year, and the number of days in a row on which the reader read. The figures SHALL be
worked out on the device from the reader's own reading and SHALL NOT be sent anywhere.

#### Scenario: Time read
- **WHEN** the reader reads and the app saves the position
- **THEN** the time since the previous save is added to the time read for that day
- **AND** a gap longer than three minutes adds only three minutes

#### Scenario: Positions that are not reading
- **WHEN** a position is stamped more than a minute away from now, as an import or a sync stamps it
- **THEN** it adds no time

#### Scenario: Finished this year
- **WHEN** the reader opens the statistics
- **THEN** the count is the finished publications whose finish date falls in the current calendar year

#### Scenario: Streak
- **WHEN** the reader read on each of the last N days, ending today or yesterday
- **THEN** the streak is N
- **AND** a day without reading yet today does not end a streak that ran to yesterday

#### Scenario: Clearing history
- **WHEN** the reader clears reading history
- **THEN** the statistics clear with it
