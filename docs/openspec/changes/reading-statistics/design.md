# Design

## Both platforms

- A pure `ReadingStatistics` type holds the figures. It takes the seconds for each day, the
  finish dates, now and a calendar, so a host test needs no device. The rules for credit and
  day key live there as static functions. The two platforms mirror each other case for case.
- A `ReadingTimeStore` keeps the seconds for each day, keyed `yyyy-MM-dd` in local time. iOS
  uses `UserDefaults`. Android uses `SharedPreferences`. It is not part of the progress
  record and not in an export.
- `ProgressStore.save` credits the gap since the stored `updatedAt` when a record exists.
  `ProgressStore.clear` clears the time store. An in-memory store takes no time store, so a
  test never writes to the app defaults.
- Display is three text rows in Settings, Privacy, above the cache row, with a footer that
  says the figures stay on the device. No chart.

## iOS

`ReadingStatistics` in `StoryArcCore`, `ReadingTimeStore` in `Persistence`, rows in
`PrivacySettings.statisticsSection`. Strings in `SettingsFeature/Resources/Localizable.xcstrings`.

## Android

`ReadingStatistics` in `core:model`, `ReadingTimeStore` in `core:persistence`,
`ReadingStatisticsRows` in `feature:settings`, drawn from `PrivacyGroup`. Strings in the four
`strings.xml` files.

## Check

- Host: `ReadingStatisticsTests` and `ReadingTimeTests` on iOS, `ReadingStatisticsTest` and
  `ReadingTimeTest` on Android.
- Android snapshot `28-reading-statistics` in light, dark and largest text.
- Device (open task): the iOS Privacy snapshot and a look at the rows on a simulator.
