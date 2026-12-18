# Look up and translate a selection

## Why

A reader of a foreign-language book, or a manga reader who is learning Japanese, needs the
meaning of a word without leaving the page. Apple Books and Google Play Books offer Look Up
and Translate on every selection. StoryArc offers neither.

Checked against the source first. Neither feature is built on either platform: a search of
both apps for `UIReferenceLibraryViewController`, `translationPresentation`,
`ACTION_PROCESS_TEXT`, `ACTION_DEFINE` and `ACTION_TRANSLATE` finds nothing.

Why the selection menu lacks them:

- iOS EPUB: `EpubReaderOpening.swift` answers `shouldShowMenuForSelection` with `false`, on
  purpose, and draws `SelectionMenu`. That menu has five colours, note, copy and search.
  The system menu, which would carry Look Up and Translate, is never shown. For a PDF,
  `PdfSelectionMenu` does the same.
- Android EPUB: `SelectionActions` is the `ActionMode` callback. It adds colours, note and
  search. It adds no look-up or translate item.
- Android PDF: `PdfSelectionBar` is drawn by the app, with the same four things.

## What changes

- A selection offers Look Up and Translate in the EPUB reader and in the text of a PDF, on
  both platforms. Each hands the selected text to the system.
- iOS: the system dictionary (`UIReferenceLibraryViewController`) and the system translation
  sheet (`translationPresentation`), which translates on the device.
- Android: the system look-up (`ACTION_DEFINE`) and translate (`ACTION_TRANSLATE`) handlers.
  If no app claims the action, the system picker of text-processing apps
  (`ACTION_PROCESS_TEXT`, read-only) is offered.

## Capabilities

- `ebook-reader`: one new requirement, *Look up and translate a selection*.

## Non-goals

- A dictionary, a word list or a translation service in the app.
- A look-up in a comic or a scanned PDF. There is no text to select.
- Any change to the highlight, note, copy or search actions.

## Other platform

Desktop clients are in preparation and have no reader yet. Not in scope.
