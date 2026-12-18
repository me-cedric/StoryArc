internal import ReadiumShared

internal import Kosync
internal import StoryArcCore

/// The two moments a KOReader sync server hears about the position. Android's
/// `EpubReaderViewModel` does the same in `initialLocator` and `record`.
extension EpubReaderModel {
    /// Before the recorded position is read, so the record read next is the merged one.
    func pullFromServer() async {
        await KosyncSync.pull(
            publication.identity, file: url, into: progress, fallback: .reflowable(progression: 0, locator: ""))
    }

    /// The chapter is the document fragment KOReader names, counted from one.
    func pushToServer(_ record: ReadingProgress, at locator: Locator) {
        KosyncSync.push(record, file: url, fragment: (readingOrder.firstIndex(of: locator.href.string) ?? 0) + 1)
    }
}
