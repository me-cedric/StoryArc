# Reading statistics

**Platforms: iOS and Android.**

## Why

A reader wants to know the time read, the books finished this year and the streak. The apps
already save a position about every 15 seconds while a reader reads, so the data is there.
Nothing shows it.

## What changes

- Each live position save credits the time since the previous save to the local day. A gap
  over three minutes counts as a break. A save stamped in the past (an import or a sync)
  credits nothing.
- Settings, Privacy, shows three lines: time read, finished this year, days in a row.
- Clearing reading history clears the statistics.
- Check of existing code: no statistics, time record or streak exists in either app. Both
  apps keep `finishedAt` on each progress record. This change builds only what is missing.

## Capabilities

### Modified Capabilities

- `reading-progress`: a new requirement, *Reading statistics*.

## Export

`library-portability` carries the reading progress. It does not need to carry the seconds read
for each day. The count of finished books and its dates travel with the progress records. The
time and streak restart on a new device. This change does not touch the export format.

## Non-goals

- No goals, no notifications, no charts, no sharing.
- No per-book time.
- No new screen. The lines sit in Privacy, where the history already is.
