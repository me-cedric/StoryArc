# Screen catalogue

The screens that both platforms name the same way, and the test that draws each one.
`lighter-visual-check` decision 4 defines the list. A change that alters one of these screens
records its reference again, looks at the new images in light, in dark and (on iOS) at the
largest text size, and commits them.

A person who adds a screen adds its row here, a snapshot test on each platform, and a step in the
accessibility audit.

## How the tests work

- **iOS snapshots.** `StoryArcSnapshotTests` is a unit-test bundle that the app hosts
  (`apps/ios/project.yml`). Each test draws the real SwiftUI view with fixture data, in light and
  in dark, on an iPhone 17 at scale 2 (402 by 874 points, iOS 26.2). It also draws the light
  appearance at the largest text size, AX5 (`accessibilityExtraExtraExtraLarge`). The reference
  images sit in `apps/ios/SnapshotTests/__Snapshots__/<Class>/<number>-<name>.<light|dark|largest>.png`.
  An image shows the first screen only. Text below the fold is not in it.
  - `pnpm snap:ios` compares each image with its reference. A changed image fails the test.
  - `pnpm snap:ios:record` records every reference again. Run it, open each changed image, and
    fix what is wrong before the commit.
  - The tolerance is 99 per cent of the pixels and 98 per cent perceptual precision. Liquid
    Glass moves its edge by a few hundred pixels from run to run, and that must not fail a test.
  - Entry 08 allows 16 per cent of its pixels to differ, because the tab bar and the accessory
    are two glass lenses that move a few levels of colour from run to run. Those two bars are a
    device screenshot case.
  - Entry 01 allows 2 per cent, because the glass edge of the two Resume capsules draws in one of
    two ways from run to run, and the two differ in 1.3 per cent of the pixels.
  - A reference belongs to one iOS version. Another version fails by a few thousand pixels or by
    a whole bar. Record again on that version.
- **iOS accessibility audit.** `CatalogueAuditTests` in the UI-test target walks the real app to
  each screen that a UI test can reach and runs Apple's `performAccessibilityAudit` over all
  kinds. A control under 44 points, a hit region that the platform names, an element with no
  description and a contrast finding on an element that the audit names fail the test. Clipped
  text, Dynamic Type and the other kinds are printed.
  - A contrast finding is printed and does not fail when it names no element, or when its element
    is cut by the window or covered by a tab bar, a toolbar or a navigation bar.
  - A contrast fault that stands for now is in `knownContrastFaults`
    (`apps/ios/UITests/CatalogueVerdict.swift`), with its reason. A steady entry that no longer
    occurs fails the test, so the list drains. `testFaintTextFails` proves that the gate fails a
    faint label, which the debug argument `-storyarc.audit.targets` draws.
  - `pnpm test:ios:audit` runs the class on a local simulator: build, install and seed, the
    corpus, then the tests. The iOS workflow runs the same class in its step *Catalogue audit*,
    after the other UI tests. Entry 02 is skipped in both, because the seed gives the device a
    library.
  - Apple's hit-region check has a floor near 24 points: it named an 18 point button and passed
    24, 30, 36, 40 and 44 on iOS 26.2. So the suite measures every button, switch, slider, stepper
    and link on the screen against 44 points itself.
  - `testAThirtyPointTargetFails` proves that the measure fails a 30 point target. A debug build
    draws six buttons from 18 to 44 points when it starts with `-storyarc.audit.targets`.
  - Clipped text is printed and does not fail, because the audit cannot tell text that a scroll
    view cuts at its edge from text that a layout clips, and it names no element for most of what
    it finds.
- **Android snapshots.** Each screen module has a Robolectric test `Catalogue<number><Name>Test`
  that draws the real Compose screen with fixture data through `catalogue()` in `:core:snapshots`,
  in light and in dark, at `w411dp-h891dp-xhdpi` (822 by 1782 pixels). A third test draws it in
  light at font scale 2.0, the largest text size the system offers. Roborazzi writes the
  reference images to `src/test/snapshots/<number>-<name>-<light|dark|largest>.png` in that
  module.
  - `pnpm snap:android` compares each image with its reference. A changed image fails the test.
    `pnpm test:android` also compares them. A plain `./gradlew test`, as the Linux CI runs it,
    does not compare them, because the references are recorded on macOS.
  - `pnpm snap:android:record` records every reference again. Open each changed image before the
    commit.
  - The same call runs the accessibility checks of `:core:snapshots` on each screen: touch
    targets, contrast and labels. A fault that stands for now is a `KnownFault` with its reason.

## The catalogue

| No. | Screen | iOS snapshot test | iOS images (light and dark) | iOS at the largest text size, `.largest.png` (2026-10-10) | iOS audit | Android |
| --- | --- | --- | --- | --- | --- | --- |
| 01 | Home with content | `LibraryCatalogueTests/testCatalogue01HomeWithContent` | `LibraryCatalogueTests/01-home-with-content` | No fault. The Home card stops growing at AX1 | `testCatalogue01HomeWithContent` | `:feature:library` `Catalogue01HomeWithContentTest`, `01-home-with-content` |
| 02 | Home on a first run | `LibraryCatalogueTests/testCatalogue02HomeFirstRun` | `LibraryCatalogueTests/02-home-first-run` | No fault | `testCatalogue02HomeFirstRun`, on a device with no library | `:feature:library` `Catalogue02HomeFirstRunTest`, `02-home-first-run` |
| 03 | Library grid | `LibraryCatalogueTests/testCatalogue03LibraryGrid` | `LibraryCatalogueTests/03-library-grid` | No fault since titles wrap. The grid is a list at this size | `testCatalogue03LibraryGridAndRail` | `:feature:library` `Catalogue03LibraryGridTest`, `03-library-grid` |
| 04 | Library list | `LibraryCatalogueTests/testCatalogue04LibraryList` | `LibraryCatalogueTests/04-library-list` | No fault since titles wrap | `testCatalogue04LibraryList` | `:feature:library` `Catalogue04LibraryListTest`, `04-library-list` |
| 05 | Publication page with a cover | `DetailAndPlayerCatalogueTests/testCatalogue05PublicationWithCover` | `DetailAndPlayerCatalogueTests/05-publication-with-cover` | No fault | `testCatalogue05PublicationWithCover` | `:feature:library` `Catalogue05PublicationWithCoverTest`, `05-publication-with-cover` |
| 05b | Publication page, file not on this device | `DetailAndPlayerCatalogueTests/testCatalogue05bPublicationUnavailable` | `DetailAndPlayerCatalogueTests/05b-publication-unavailable` | No fault on the first screen | not reachable: needs an unreachable source | `:feature:library` `Catalogue05bPublicationUnavailableTest`, `05b-publication-unavailable` |
| 06 | Publication page without a cover | `DetailAndPlayerCatalogueTests/testCatalogue06PublicationWithoutCover` | `DetailAndPlayerCatalogueTests/06-publication-without-cover` | No fault | `testCatalogue06PublicationWithoutCover` | `:feature:library` `Catalogue06PublicationWithoutCoverTest`, `06-publication-without-cover` |
| 07 | Full player | `DetailAndPlayerCatalogueTests/testCatalogue07FullPlayer` | `DetailAndPlayerCatalogueTests/07-full-player` | No fault | `testCatalogue07And08Player` | `:app` `Catalogue07FullPlayerTest`, `07-full-player` |
| 08 | Compact player bar | `DetailAndPlayerCatalogueTests/testCatalogue08CompactPlayerBar` | `DetailAndPlayerCatalogueTests/08-compact-player-bar` | Fault: the bar cuts the title to one line | `testCatalogue07And08Player` | `:app` `Catalogue08CompactPlayerBarTest`, `08-compact-player-bar` |
| 09 | Settings root | `SettingsCatalogueTests/testCatalogue09SettingsRoot` | `SettingsCatalogueTests/09-settings-root` | No fault | `testCatalogue09To11SettingsAndSources` | `:feature:settings` `Catalogue09SettingsRootTest`, `09-settings-root` |
| 10 | Sources list | `SettingsCatalogueTests/testCatalogue10SourcesList` | `SettingsCatalogueTests/10-sources-list` | No fault since the status goes under the name | `testCatalogue09To11SettingsAndSources` | `:feature:settings` `Catalogue10SourcesListTest`, `10-sources-list` |
| 11 | Source detail | `SettingsCatalogueTests/testCatalogue11SourceDetail` | `SettingsCatalogueTests/11-source-detail` | No fault | `testCatalogue09To11SettingsAndSources` | `:feature:settings` `Catalogue11SourceDetailTest`, `11-source-detail` |
| 12 | The sync section of settings | `SettingsCatalogueTests/testCatalogue12SettingsSync` | `SettingsCatalogueTests/12-settings-sync` | No fault | `testCatalogue12SettingsSync` | `:feature:settings` `Catalogue12SyncSectionTest`, `12-sync-section` |
| 13 | Downloads and storage | `SettingsCatalogueTests/testCatalogue13DownloadsAndStorage` | `SettingsCatalogueTests/13-downloads-and-storage` | Fault: the large title ends in an ellipsis. The system draws the bar | `testCatalogue13Downloads`, which audits the tab and the settings group | `:app` `Catalogue13DownloadsTest`, `13-downloads` |
| 14 | Search at rest | `LibraryCatalogueTests/testCatalogue14SearchAtRest` | `LibraryCatalogueTests/14-search-at-rest` | Fault: the titles under the covers end in an ellipsis after two lines | `testCatalogue14SearchAtRest` | `:feature:library` `Catalogue14SearchAtRestTest`, `14-search-at-rest` |
| 15 | Comic or PDF reader chrome | `ReaderCatalogueTests/testCatalogue15ComicReaderChrome` | `ReaderCatalogueTests/15-comic-reader-chrome` | No fault | `testCatalogue15ReaderChrome` | `:feature:reader` `Catalogue15ReaderChromeTest`, `15-reader-chrome`. The comic reader only |
| 16 | Reading themes sheet | `ReaderCatalogueTests/testCatalogue16ThemeSheet` | `ReaderCatalogueTests/16-theme-sheet` | No fault | `testCatalogue16ThemeSheet` | `:feature:epubreader` `Catalogue16ThemeSheetTest`, `16-theme-sheet`. The preview box is empty, because Robolectric does not draw a web view |
| 17 | Library A to Z rail | `LibraryCatalogueTests/testCatalogue17LibraryAToZRail` | `LibraryCatalogueTests/17-library-a-to-z-rail` | No fault since titles wrap | `testCatalogue03LibraryGridAndRail` | `:feature:library` `Catalogue17LibraryRailTest`, `17-library-a-to-z-rail` |
| 18 | Library with the skipped notice | `LibraryCatalogueTests/testCatalogue18LibrarySkippedNotice` | `LibraryCatalogueTests/18-library-skipped-notice` | No fault since the notice wraps. It fills most of the first screen | `testCatalogue18LibrarySkippedNotice`, on a device whose scan skipped a file | `:feature:library` `Catalogue18LibrarySkippedNoticeTest`, `18-library-skipped-notice`. Android keeps its Material 3 notice, with two text buttons |

Android also draws six states that have no iOS twin yet, in light and dark: `Catalogue01HomeHeroStatesTest`
(`01b-home-finish-and-next`, `01c-home-finish-alone`, `01d-home-source-away`, `01e-home-after-finish`,
`01f-home-pinned-shelves`) and `Catalogue05cCoverChooserCandidatesTest` (`05c-cover-chooser-candidates`, drawn
through a recording transport). `01b` records a fault: "Next in series" wraps one letter per line on the
hero card. Record it again after the fix.

Entry 05b is not in the first list of the change. It holds a fault that the snapshots found, and
its test keeps that fault from coming back.

### Entries added on 2026-10-10 (iOS only)

These draw states that a later task owed a frame for. Each has a light and a dark image. The
`.largest.png` image exists where the largest size shows something the default size does not.
`LocalisedCatalogueTests` sets the interface language for the draw and puts it back.

| No. | Screen | iOS snapshot test | iOS images |
| --- | --- | --- | --- |
| 19a to 19e | Publication page, provenance in French: title not downloaded, server stopped, library removed, second place; and 19e, the sentence a stale page route answers in an alert | `LocalisedCatalogueTests/testCatalogue19*` | `LocalisedCatalogueTests/19*` (no largest image: the page at that size shows no sentence, and the alert differs from run to run) |
| 20a, 20b | Skipped notice for `protected.aax` in Spanish, and in English as the control | `LocalisedCatalogueTests/testCatalogue20*` | `LocalisedCatalogueTests/20a-*`, `20b-*`. At the largest size the sentence takes the whole width beside the icon, and *Show* and the close button share the row under it, so *Show* stays on the first screen (task 28.4, fixed 2026-10-23) |
| 21a, 21b | Alert for a refused `.txt` file in French, and in English as the control | `LocalisedCatalogueTests/testCatalogue21*` | `LocalisedCatalogueTests/21a-*`, `21b-*` (no largest image: the alert's dim layer differs from run to run at that size) |
| 22 | Cover chooser with three candidates and their pictures | `EdgeStateCatalogueTests/testCatalogue22CoverCandidatesWithPictures` | `EdgeStateCatalogueTests/22-*` |
| 23 | Home when an audiobook was read last | `EdgeStateCatalogueTests/testCatalogue23HomeWithAnAudiobookHero` | `EdgeStateCatalogueTests/23-*` |
| 24 | Source detail at "1 of 1 title" | `EdgeStateCatalogueTests/testCatalogue24SourceDetailOneOfOneTitle` | `EdgeStateCatalogueTests/24-*` |
| 25a, 25b | A tall comic page at Fit to Width, with Slide and with Page curl stored | `EdgeStateCatalogueTests/testCatalogue25*` | `EdgeStateCatalogueTests/25a-*`, `25b-*` (no largest image) |
| 26 | The two pinned sections of Home: a collection and a reading list | `EdgeStateCatalogueTests/testCatalogue26HomeWithPinnedShelves` | `EdgeStateCatalogueTests/26-*` (no largest image) |
| 27 | The import result with one position both devices had moved on in: the title, both positions, and *Use the other position* | `SettingsCatalogueTests/testCatalogue27ImportResultWithAConflict` | `SettingsCatalogueTests/27-*` |

### Catalogue entry with page streaming (2026-12-18)

`opds-page-streaming` task 4.3. The actions of a catalogue entry that offers OPDS-PSE page
streaming beside its download. The iOS snapshot (task 4.4) draws the whole detail page; the cover
fills most of the first screen, so the actions sit at the bottom edge and the formats below them.

| No. | Screen | iOS snapshot test | iOS images | Android images |
| --- | --- | --- | --- | --- |
| 29 | Catalogue entry actions with *Read without downloading* | `FeatureScreenCatalogueTests/testCatalogue29CatalogueStreamActions` | `FeatureScreenCatalogueTests/29-catalogue-stream-actions` | `:feature:library` `Catalogue29CatalogueStreamActionsTest`, `29-catalogue-stream-actions` |

### Add a WebDAV folder (2026-12-18)

`webdav-source` tasks 1.7 and 2.5b. The sheet that adds a WebDAV folder, at rest. The sheet's scrim
and drag handle belong to the system window and are not drawn. The folder browser has no entry: it
loads its rows through a client into private state, so a fixture listing needs a new seam.

| No. | Screen | iOS snapshot test | iOS images | Android images |
| --- | --- | --- | --- | --- |
| 30 | Add a WebDAV folder sheet | `SourceSheetCatalogueTests/testCatalogue30AddWebDavSheet` | `SourceSheetCatalogueTests/30-add-webdav-sheet` | `:feature:library` `Catalogue30AddWebDavSheetTest`, `30-add-webdav-sheet` |

### Add a Komga server sheet (2026-12-18)

`komga-server` task 3.4. The sheet that adds a Komga server, at rest. The sheet's scrim and drag
handle belong to the system window and are not drawn.

| No. | Screen | iOS snapshot test | iOS images | Android images |
| --- | --- | --- | --- | --- |
| 31 | Add a Komga server sheet | `SourceSheetCatalogueTests/testCatalogue31AddKomgaSheet` | `SourceSheetCatalogueTests/31-add-komga-sheet` | `:feature:library` `Catalogue31AddKomgaSheetTest`, `31-add-komga-sheet` |

### Add an Audiobookshelf server sheet (2026-12-18)

`audiobookshelf-server` tasks 3.1 and 6.3. The sheet that adds an Audiobookshelf server, at rest.
The library list, book list and book detail have no entry: they load through a client into
private state, so a fixture needs a new seam (task 6.7).

| No. | Screen | iOS snapshot test | iOS images | Android images |
| --- | --- | --- | --- | --- |
| 32 | Add an Audiobookshelf server sheet | `SourceSheetCatalogueTests/testCatalogue32AddAudiobookshelfSheet` | `SourceSheetCatalogueTests/32-add-audiobookshelf-sheet` | `:feature:library` `Catalogue32AddAudiobookshelfSheetTest`, `32-add-audiobookshelf-sheet` |

### Screens of the changes of 2026-12 (iOS only, 2026-12-19)

All in `FeatureScreenCatalogueTests`, with fixture data and no network. Each has a light, a dark
and a largest-text image. The recap sheet sets its state on the model and does not ask the system
model.

| No. | Screen | iOS snapshot test | iOS images |
| --- | --- | --- | --- |
| 33a | KOReader sync form with no account (`koreader-progress-sync` 3.4a) | `testCatalogue33aKosyncNoAccount` | `33a-kosync-no-account` |
| 33b | KOReader sync with an account and a server that did not answer: grey status, *Turn off* in the destructive style | `testCatalogue33bKosyncUnreachable` | `33b-kosync-unreachable`. At the largest size the address breaks inside the port number |
| 34 | Settings, Privacy, with the reading statistics rows (`reading-statistics` 2.4), fixed figures | `testCatalogue34SettingsPrivacy` | `34-settings-privacy` |
| 35 | Settings, Reading, with the *Panel by panel* row (`panel-by-panel-view` 5.3) | `testCatalogue35SettingsReading` | `35-settings-reading` |
| 36a | Recap sheet with a stub result, partial (`story-so-far` 5.1) | `testCatalogue36aRecapSheet` | `36a-recap-sheet` |
| 36b | Recap sheet, *A recap could not be made here.* | `testCatalogue36bRecapFailed` | `36b-recap-failed` |
| 37a | EPUB selection menu: five colours and five verbs (`look-up-and-translate` 2.4) | `testCatalogue37aEpubSelectionMenu` | `37a-epub-selection-menu` |
| 37b | PDF selection menu over a white page | `testCatalogue37bPdfSelectionMenu` | `37b-pdf-selection-menu` |
| 38 | Shelves, empty, with the *Library / Shelves* picker (`device-walk-fixes-and-activity` 5.3) | `testCatalogue38ShelvesEmpty` (iOS), `Catalogue38ShelvesEmptyTest` (Android) | `38-shelves-empty` |
| 39 | Activity list, one job running (`device-walk-fixes-and-activity` 1.5) | `testCatalogue39ActivityRunning` and its three siblings (iOS), `CatalogueActivityTest` (Android) | `39-activity-running` |
| 40 | Activity list, several jobs (`device-walk-fixes-and-activity` 1.5) | `testCatalogue39ActivityRunning` and its three siblings (iOS), `CatalogueActivityTest` (Android) | `40-activity-several` |
| 41 | Activity list, a failed job with Try again (`device-walk-fixes-and-activity` 1.5) | `testCatalogue39ActivityRunning` and its three siblings (iOS), `CatalogueActivityTest` (Android) | `41-activity-failed` |
| 42 | Activity list, a job waiting offline (`device-walk-fixes-and-activity` 1.5) | `testCatalogue39ActivityRunning` and its three siblings (iOS), `CatalogueActivityTest` (Android) | `42-activity-waiting` |

### Foldable postures (2026-10-24)

`foldables-and-iphone-duo` task 4.1. The posture is the state the entry draws: **flat** (open,
with a fold that separates the display), **tabletop** (half open, fold horizontal), **book** (half
open, fold vertical) or **outer** (closed, the outer display). Each has a light and a dark image,
at the default text size. The fold and the posture are injected: `LocalPostureOverride` on
Android, a fold value on iOS. iOS draws at the iPhone Duo sizes (inner 669 x 951 points, outer
466 x 678 points); Android draws at the Pixel Fold sizes (841 x 701 dp open, 701 x 841 dp for
tabletop, the closed size for outer).

| No. | Screen | Posture | iOS images | Android images |
| --- | --- | --- | --- | --- |
| 15b | Comic reader, one page beside the fold | flat | `ReaderCatalogueTests/15b-reader-fold-inner` | drawn by `HingeSlotsTest` and `HingeWiringTest`, no image |
| 15c | Comic reader, page above and controls below | tabletop | `ReaderCatalogueTests/15c-reader-tabletop` | `:feature:reader` `Catalogue15cReaderTabletopTest`, `15c-reader-tabletop` |
| 15d | Comic reader, right-to-left spread with the gutter on the fold | book | `ReaderCatalogueTests/15d-reader-book-rtl` | `:feature:reader` `Catalogue15dReaderBookTest`, `15d-reader-book-rtl` |
| 15e, 15f | Comic reader in Split View, each side, with a left inset | flat | `ReaderCatalogueTests/15e-reader-split-left`, `15f-reader-split-right` | not applicable: Android has no Split View with a side inset |
| 15 | Comic reader chrome | outer | `ReaderCatalogueTests/15-comic-reader-chrome-duo-outer` | `:feature:reader` `Catalogue15eReaderChromeFoldOuterTest`, `15-reader-chrome-fold-outer` |
| 07 | Full player | outer | `DetailAndPlayerCatalogueTests/07-full-player-duo-outer` | `:app` `Catalogue07FullPlayerTest`, `07-full-player-fold-outer` |
| 03 | Library grid | outer | `LibraryCatalogueTests/03-library-grid-duo-outer` | `:feature:library` `Catalogue03LibraryGridTest`, `03-library-grid-fold-outer` |

A snapshot cannot show the hand-over itself, a real hinge angle or a reserved region that the
device reports. `ReaderResizeTests` (iOS) and `ReaderFoldResizeTest` (Android) prove the
hand-over keeps the page, the open menu and the voice. A person with a device proves the rest
(`docs/mvp-device-checklist.md`).

## What a snapshot cannot show

A screen in this list can still need one device screenshot, taken from a booted simulator, for the
parts that a snapshot does not draw. Take one for each appearance, and shrink it with
`pnpm frames:shrink`.

- **The tab bar and navigation between screens.** Entry 08 draws the tab bar in a `TabView`, but
  the shell's real tab bar, the sidebar on an iPad and the transitions need the running app.
- **The Downloads tab.** `DownloadsDestination` lives in the app target and reads the live
  download store, so its content depends on the device. Entry 13 draws *Downloads and storage* in
  settings instead. `CatalogueAuditTests` audits the tab on a seeded device.
- **The content of a web view.** The reflowable reader draws a page in a web view. Entry 16 draws
  the theme sheet, which has no web view; the page behind it is a device screenshot case.
- **System interface.** The status bar and the Dynamic Island, the keyboard, share sheets, file
  and folder pickers, the lock screen, widgets and CarPlay.
