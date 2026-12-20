# Tasks

Test first. A tick means the code exists and a check asserts it. It does not mean anyone
watched it work on a device.

## 1. Android

- [x] 1.1 `SystemTextActionTest`: look-up is `ACTION_DEFINE`, translate is `ACTION_TRANSLATE`, the fallback is a read-only `ACTION_PROCESS_TEXT` chooser. `core/designsystem`.
- [x] 1.2 `SystemTextAction.kt` and the two `ActionMode` items in `SelectionActions`, wired in `EpubReaderActivity`.
- [x] 1.3 `PdfSelectionBar` buttons and `PdfTextLayers` wiring.
- [x] 1.4 Four-language strings in `feature/epubreader` and `feature/reader`.
- [ ] 1.5 Re-record the Android snapshot of the PDF selection bar, if one exists: `pnpm snap:android:record`. No snapshot of `PdfSelectionBar` or `SelectionActions` existed at the start of this change.
- [x] 1.6 Device check on API 36: both items appear in the EPUB selection bar and the PDF bar, and open the system handler.
  Seen (2026-12-19, API 36 emulator): in the EPUB selection bar both items appear. In the PDF selection bar both appear after fixing the bar overflow (it was one row of eleven controls and clipped Search, Look up, Translate and Deselect off-screen; it is now two rows like iOS's `PdfSelectionMenu`, with the five colours and Deselect first). Look up opens `com.google.android.googlequicksearchbox/.ImplicitDefineSearchEntrypointInternal` and Translate opens `.ImplicitTranslateSearchEntrypointInternal`, from both the EPUB and the PDF bars; both show the Google consent page on this image before any word or translation. Not seen: a system app that answers the intent without a consent page.

## 2. iOS

- [x] 2.1 `SystemTextActions.swift` (`SystemText`, `systemTextSheets`) in `DesignSystem`.
- [x] 2.2 `SelectionMenu` and `PdfSelectionMenu` actions; state and modifiers in `EpubReaderView` and `PdfTextControls`.
- [x] 2.3 Four-language strings in both catalogues.
- [x] 2.4 iOS snapshots of the selection menus: both are app views, so entries 37a (`SelectionMenu`) and 37b (`PdfSelectionMenu` over a white page) are in `FeatureScreenCatalogueTests`, looked at in light, dark and largest. Faults fixed: the PDF menu drew white icons on glass over a white page (now `storyArcGlassText`), and five icons ran off the screen at the largest size (icon rows capped at `xxxLarge`). The system Look Up and Translate sheets are not drawn.
- [~] 2.5 Device check on iOS 26: Look Up opens the dictionary, Translate opens the translation sheet, from the EPUB popover and from the PDF menu.
  Seen (2026-12-19, iPhone 17 Pro simulator, iOS 27.0): from the EPUB popover, Look up opens the system dictionary sheet with the word, and Translate opens the system translation sheet. From a PDF selection on `Field Notes`, the selection menu shows `Look up` and `Translate`: Look up opens the system dictionary sheet titled `Field` with `No Content Found` (this simulator has no installed dictionary), and Translate opens the Apple consent sheet (`The selected content will be sent to Apple to process the translation…`, Continue). The consent page was not continued. Not seen: a real device, a dictionary entry on the simulator. The system sheet says the text is sent to Apple unless offline translation is on, then asks to continue; its text is cut at both edges on this simulator.

## 3. Release notes

- [x] 3.1 One line in `RELEASE_NOTES.md` under `## Unreleased`, four languages.
