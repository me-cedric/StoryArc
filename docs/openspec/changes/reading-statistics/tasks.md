# Tasks

A tick means the code exists and a host check asserts it. It does not mean anyone saw it on a device.

## 1. Pure type and store

- [x] 1.1 Test first: `ReadingStatisticsTests.swift` and `ReadingStatisticsTest.kt` (total, year, streak, credit, day key).
- [x] 1.2 `ReadingStatistics` on both platforms.
- [x] 1.3 Test first: `ReadingTimeTests.swift` and `ReadingTimeTest.kt` (credit on save, no credit for a past stamp, clear).
- [x] 1.4 `ReadingTimeStore` on both platforms, wired into `ProgressStore.save` and `clear`.

## 2. Screen

- [x] 2.1 iOS rows in `PrivacySettings`, strings in four languages.
- [x] 2.2 Android rows in `PrivacyGroup`, strings in four languages.
- [x] 2.3 Android snapshot `Catalogue28ReadingStatisticsTest`, looked at in light, dark and largest.
- [x] 2.4 iOS snapshot of Privacy with the rows, entry 34 (`FeatureScreenCatalogueTests`), looked at in light, dark and largest. It draws fixed figures through `PrivacySettings.fixedFigures`, so the cache and history sizes of the device do not change the image.

## 3. Release notes and gates

- [x] 3.1 One line in `RELEASE_NOTES.md`, four languages, if the Play text stays under 500 characters.
- [x] 3.2 `pnpm lint`, `pnpm spec:validate`, `pnpm spec:guard`.
