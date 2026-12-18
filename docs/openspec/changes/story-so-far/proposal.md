# The story so far

## Why

A reader who opens a book after a long gap has lost the thread. A short recap of what
happened up to the current position helps. The recap must stay on the device, and it must
not tell the reader anything from after their position.

Checked against the source first. Neither app has this: a search of both apps for
`FoundationModels`, `SystemLanguageModel` and `recap` finds nothing.

## What changes

- iOS, EPUB only. The reader menu gets a row, *Story so far*. It is present only when the
  on-device system language model (Foundation Models, Apple Intelligence) is available, and
  there is a position to recap.
- When the model is available and the reader was away from this book for 7 days or more,
  opening the book offers the recap once, in a system alert. The reader can decline.
- The model gets only text from the start of the book up to the current position.
- The result shows in a system sheet as plain text, labelled as made on this device and
  possibly wrong.
- A recap is cached on the device, per book and position, and the cache is cleared with the
  reading history.
- When the model is unavailable there is no row and no offer, and no error.

## Capabilities

- `ebook-reader`: one new requirement, *Story so far*.

## Non-goals

- A recap in a comic, a PDF or an audiobook. Only EPUB.
- A recap that uses a server, a cloud model or a download. Private Cloud Compute is not used.
- A recap of text after the position, a character list or a question and answer.
- Storing the recap beyond the cache above. No analytics.

## Other platform

Android: no on-device system model with a public, stable API is assumed. The candidates,
ML Kit GenAI on AICore (Gemini Nano), need a model that Google Play services downloads, and
they run on a short list of devices. That breaks the rule of no download from a third party.
Nothing is built on Android. If a stable API without a download appears, a later change can
add it under the same rules.

Desktop clients have no reader yet. Not in scope.
