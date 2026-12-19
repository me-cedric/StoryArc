# Tasks

Test first. A tick means the code exists and a check asserts it. It does not mean anyone
watched it work on a device.

## 1. Pure rules (StoryArcCore)

- [x] 1.1 `StorySoFarTests`: gap rule, text up to a position, chunking, the 20 chunk bound, recap by chunk then by recap with a stub model.
- [x] 1.2 `StorySoFar.swift` and the `RecapModel` protocol.

## 2. Cache (Persistence)

- [x] 2.1 `RecapStoreTests`: save, read by position, replace, clear; `ProgressStore.clear()` clears it.
- [x] 2.2 `RecapStore.swift` and the hook in `ProgressStore`.

## 3. Reader (StoryArcEpub)

- [x] 3.1 `SystemRecapModel` and the text walk in `EpubStorySoFar.swift`.
- [x] 3.2 State on `EpubReaderModel`; gap read at open.
- [x] 3.3 Menu row, sheet and offer alert in `EpubReaderMenu.swift` and `EpubReaderView.swift`.
- [x] 3.4 Four-language strings.

## 4. Release notes

- [x] 4.1 One line in `RELEASE_NOTES.md` under `## Unreleased`, four languages, if the Play text stays within 500 characters.

## 5. Open, needs a device

- [x] 5.1 iOS snapshots of the recap sheet, entries 36a (a stub result) and 36b (could not make a recap), looked at in light, dark and largest. The two grey lines were 4.2:1 in light: now `textSecondary`.
- [ ] 5.2 Device check on an Apple Intelligence iPhone with iOS 26: the row appears, the recap is made with Airplane Mode on, and a book not opened for 7 days shows the offer.
- [ ] 5.3 Device check on a device without the model: no row, no offer, no error.
- [ ] 5.4 Check a real EPUB: the recap holds nothing from after the position.
- [ ] 5.5 Android: nothing built. Recheck for a stable on-device API without a download when the Android floor moves.
