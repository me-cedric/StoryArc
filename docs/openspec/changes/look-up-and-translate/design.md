# Design

## Why the actions are added to our own menu

Both platforms already draw their own selection menu, for the colours. So the system actions
do not appear by themselves, and each menu gets two verbs.

## iOS

- `DesignSystem/SystemTextActions.swift`: `SystemText` (`lookUp(String)`, `translate(String)`)
  and one view modifier, `systemTextSheets(_:)`, taking a `Binding<SystemText?>`. Setting the
  value presents the sheet; closing it clears the value.
  - Look Up: a `UIReferenceLibraryViewController` in a sheet. `#if os(iOS)`, because the
    package also builds for macOS on the host.
  - Translate: `translationPresentation(isPresented:text:)` of the Translation framework.
- `SelectionMenu` (EPUB) and `PdfSelectionMenu` (PDF) gain two icon actions. The action copies
  the selected text into the state of the reader view, and drops the selection so the menu
  closes first. The reader view owns the sheets, because the popover is gone by then.
- Strings: `annotations.lookUp`, `annotations.translate` (EPUB module),
  `reader.pdf.lookUp`, `reader.pdf.translate` (PDF module), four languages each.

## Android

- `core:designsystem` `SystemTextAction.kt`: `SystemTextAction { LOOK_UP, TRANSLATE }` and
  `Context.sendToSystem`. LOOK_UP sends `Intent.ACTION_DEFINE`, TRANSLATE sends
  `Intent.ACTION_TRANSLATE`, both with `EXTRA_TEXT`. On `ActivityNotFoundException` it opens
  a chooser of `ACTION_PROCESS_TEXT` handlers, read-only. Both actions exist at the API 31
  floor.
- EPUB: `SelectionActions` adds two `ActionMode` items. `EpubReaderActivity` reads the
  selection from the navigator and calls `sendToSystem`.
- PDF: `PdfSelectionBar` gains two icon buttons. `PdfTextLayers` sends the text and clears
  the selection.
- Strings: `epub_look_up`, `epub_translate`, `reader_pdf_look_up`, `reader_pdf_translate`.

## Privacy

The text leaves the app only to the handler the system or the reader picks. No call of ours,
no analytics. AGENTS.md section 2 holds.
