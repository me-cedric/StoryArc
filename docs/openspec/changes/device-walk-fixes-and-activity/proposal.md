# Device-walk fixes and a global activity indicator

**Platforms: iOS and Android, except where an item names one.**

## Why

The owner used the v0.2.5 production build on an Android tablet and on an iPhone, and met five
problems. Each has a cause that was read in the source on 2026-12-30. None was run on a device,
and the cause of the third one is a ranked hypothesis.

1. After the reader saved a Kavita library, nothing on a main page said that the first read was
   running, or how far it was. The first read can also fail without a word, and nothing tries it
   again. The reader had to open Settings, then the library, and ask for a retry. The only line
   that exists is the "still being read" text inside the Library tab, and it has no step or
   percentage.
2. Collections and reading lists on a Kavita server were found only through Library, the
   three-dot menu and Shelves. The home surface may not ask a server for anything, so a server's
   shelves reach it only after the reader has opened Shelves once.
3. On Android mostly, opening a comic from a Kavita reading list said that Kavita did not send
   it, while the same comic opened from search. The list route buffers the whole file in
   memory and turns every failure, including an out-of-memory error, into that one sentence.
   On iOS the same route names the cached file differently from the chapter list, so one chapter
   can hold two progress records.
4. On iOS, picking a folder as a library folder ended in "Cannot open this file". The picker's
   completion can run after the pick state was cleared, and the fallback sends the folder to the
   single-file importer.
5. The Android source detail screen stacks five plain centred text buttons. The new Browse action
   looks the same as Remove. iOS draws the same actions as a grouped list.

The reader also asked for something that does not exist yet: one place on the main pages, like
the activity area of Plex Desktop, that says what the app is doing now: syncing, loading a comic,
downloading in the background.

## What changes

- A background activity indicator on Home, Library and Downloads, on both platforms. It shows
  one line for the most important running job and opens a list of all of them. Each job names
  its step, and a percentage when the total is known. The jobs are: the first read and each later
  read of a source, a library sync to a sync place, a comic or book being fetched to open, a
  download, and a progress report that is waiting to be sent.
- Saving a Kavita, Komga or Audiobookshelf source starts its first read at once, shows it in the
  indicator, and tries a failed read again on the same schedule as an unreachable source. A read
  that ends in failure leaves a row that says so, with a Try again action.
- A server's collections and reading lists are written down each time the app reads that
  server, so Home lists them without a visit to Shelves. Home gets one heading entry, and
  Library gets Shelves as a visible segment, not only a menu item.
- Opening a Kavita reading-list entry fetches the chapter to disk through the download queue,
  names the real reason when it fails, and uses the same cache file name and publication identity
  as the chapter list, so progress agrees from both routes.
- Picking a folder on iOS always adds a folder. A directory never reaches the single-file
  importer, and a folder that cannot be added says why. A folder on a provider such as iCloud
  Drive shows items that are not downloaded yet, and downloads one when it is opened.
- The Android source detail screen draws its actions as rows in one grouped list, with Remove
  last and in the destructive style.
- Check of existing code on 2026-12-30: no activity indicator, activity centre or equivalent
  exists in either app. `LibraryNotice` and `DownloadBanner` are the nearest, and each is local to
  one screen. Home shelves from a server are read from `RememberedShelf`, written only by the
  Shelves screen. `STATUS.md` rows for `collections-and-reading-lists` and `kavita-server` were
  read; neither claims this is built.

## Capabilities

### New Capabilities

- `background-activity`: the indicator, the job list, and the rule that a save starts a visible
  read.

### Modified Capabilities

- `collections-and-reading-lists`: server shelves on Home without a visit to Shelves, and a
  visible way into Shelves.
- `kavita-server`: opening a reading-list entry, the failure it names, and one identity for a
  chapter on every route.
- `local-library`: a picked folder is always a folder, a failure says why, and provider items
  that are not downloaded.
- `sources`: the layout of a source's actions on Android.

## Non-goals

- No notification, widget, Live Activity or system progress surface. Those exist for downloads
  (`lock-screen-download-progress`) and stay as they are.
- No new sync protocol and no change to what a sync sends. Only what the app says about it.
- No cancel or pause control for a source read or a library sync. Downloads keep the controls
  they have in the Downloads destination.
- No change to the 60-series size of the first Kavita read, and no paging of that read.
- No change to the rule that Home never contacts a source. Home reads what a server read left
  behind.
- No desktop client. The desktop apps are base only (`ADR-0018`) and take this in a later change.

## Open owner decisions

None block planning. Two choices are recorded in `design.md` as assumptions, so the owner can
overrule them: the indicator is a bar action on phones and a rail footer on wide windows, and the
Shelves segment shows on phones only because wide windows already have Shelves in the sidebar.
