# UI currency audit, 2026-12-30

The owner said that some iOS screens look like older iOS, and asked for the same check on
Android. Two read-only reviews scanned the source and a sample of the snapshots. No code was
changed. Counts were spot-checked with `grep` on 2026-12-30.

**Limits of this audit.**

- It did not read Apple's or Google's live guidelines. It compared the code with the
  platform APIs and with `AGENTS.md` §6. An API named below must be checked against the SDK in
  use before a change.
- The iOS floor is 26.1, and CI builds with Xcode 27.1. Nothing here tests iOS 27.3.1 behaviour.
- The Android `material3` pin is `1.5.0-alpha26`. No Expressive API below was checked against
  that artifact.
- Snapshots are drawn by a host-hosted renderer. A finding that rests on a snapshot alone is
  marked.

## iOS

| # | Where | What is old | Modern form | Seen |
| --- | --- | --- | --- | --- |
| 1 | `PlayerFeature/FullPlayerView.swift` (transport row, Chapters/Speed/Sleep row) | Bare `.buttonStyle(.plain)` glyphs on a flat page | `.glass` buttons inside a `GlassEffectContainer`, play/pause `.glassProminent`, symbol replace transition | Visible |
| 2 | 14 `.buttonStyle(.bordered)` sites (`EndOfPublication`, `ShelvesView`, `CatalogueSheet`, `DownloadBanner`, `PrivacySettings`, and others) | A tonal capsule beside plain text. `AGENTS.md` §6 calls this a fault on iOS 26 | `.glass` or `.borderless` | Visible |
| 3 | 4 `.background(.bar)` sites (`DownloadBanner`, `ShareFetch`, `WhatsNewSheet`, `PdfMarkList`) | The translucent-bar look from before iOS 26 | `safeAreaBar` or `safeAreaInset` with a scroll edge effect | Unconfirmed on a device |
| 4 | `ThumbnailStrip.swift`, `CoverGrid.swift` badges | `.thinMaterial` or `.regularMaterial` blur | `.glassEffect`, or a flat scrim | Minor |
| 5 | About 30 `RoundedRectangle(cornerRadius:)` sites; 0 `ConcentricRectangle` | Fixed radii that do not follow the container corner | `ConcentricRectangle` where a card sits in a sheet or at the screen edge | Minor |
| 6 | `HomeRow.swift` | `NavigationLink(destination:)` | `NavigationLink(value:)` | Not visible |
| 7 | `ZoomablePageSelection.swift` | `UISelectionFeedbackGenerator` | `sensoryFeedback` | Not visible |
| 8 | 18 `.alert` sites | Some are choices, not notices | `confirmationDialog` for a choice | Minor |
| 9 | No `symbolEffect` in the app | Static symbols | Symbol effects where a state changes | Minor |

Already current: `Tab {}` with `.sidebarAdaptable` and `tabBarMinimizeBehavior`, `glassEffect`
behind `storyArcGlass`, 11 `.glassProminent` sites, `scrollEdgeEffectStyle`,
`ContentUnavailableView`, `ShareLink`, `presentationDetents`. No `NavigationView`,
`foregroundColor`, `cornerRadius`, `navigationBarItems` or `actionSheet` remain.

Unverified: the Settings `Form` and toggles look older in `35-settings-reading`. That may be the
renderer. Check it on a simulator.

## Android

| # | Where | What is old | Modern form | Seen |
| --- | --- | --- | --- | --- |
| 1 | 23 plain `TopAppBar` calls (source, series, SMB, Komga, WebDAV and catalogue browsers; Settings) | Small top bar. Library, Home and Detail already use the flexible bars | `MediumFlexibleTopAppBar` with `exitUntilCollapsed` | Visible |
| 2 | 197 `Button(` and 69 `IconButton(` calls | No press-morph shapes or size tiers | `ButtonDefaults.shapes()` first on the hero actions | Visible |
| 3 | 13 `LinearProgressIndicator` calls against 5 wavy uses (`DownloadsParts`, `PlayerScreen`, `CompactPlayerBar`, the two reader menu sheets, `PublicationDetailScreen`, `KomgaBrowserScreen`) | Flat bars next to `HomeCards`, which is wavy | `LinearWavyProgressIndicator` for active playback and transfers | Visible |
| 4 | `SettingsScreen.kt`, `SourceDetailScreen.kt` (16 `ListItem` sites) | Flat rows | `SegmentedListItem` groups | Visible |
| 5 | 141 `Icons.Filled`, 0 `Rounded` | Legacy filled set | Material Symbols Rounded | Minor |
| 6 | `EpubChrome` has a `HorizontalFloatingToolbar`; `SelectionMenu.kt` and `PdfSelectionBar.kt` hand-build a `Surface` | Two looks for one idea | Reuse the floating toolbar | Minor |
| 7 | 67 `RoundedCornerShape(`, 4 `MaterialTheme.shapes`, 0 `MaterialShapes` | Shapes bypass the theme | Route shapes through the five theme slots | Minor |
| 8 | `OfflineSourceScreen.kt` | Raw `CircularProgressIndicator` in a `Button` | The repo's loading indicator wrapper | Minor |
| 9 | `EpubEndOfPublication.kt:115` | A spacing token passed as a corner radius | A radius token | Minor |

Already current: `MaterialExpressiveTheme` with the expressive motion scheme, `ShortNavigationBar`
and `WideNavigationRail`, `AppBarWithSearch`, `HorizontalFloatingToolbar`, predictive back,
edge to edge, `ListDetailPaneScaffold`, `LoadingIndicator`. `SegmentedButton` is banned by
`NoSegmentedButtonsTest`; the connected button group uses `ToggleButton`.

## What to do next

These are visible changes to many screens, so each needs a spec first. The proposal is one change,
`current-platform-components`, with one task group for each platform and a snapshot pass in light,
dark and largest text for every touched screen. Start with the items marked Visible.
