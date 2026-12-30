package app.storyarc.feature.library

import app.storyarc.core.model.RememberedShelfKind

/**
 * Where the shelves screen opens: a Home heading carries its kind, so "Reading lists" lands on
 * the reading lists rather than at the top (`collections-and-reading-lists`, task 5.3).
 * iOS's `ShelvesFocus` is the twin.
 */
object ShelvesFocus {
    /**
     * The grid index of a section's heading. The collections heading is first. The lists heading
     * follows the collections' tiles, or the one "new collection" button when there are none.
     */
    fun headingIndex(kind: RememberedShelfKind, collectionTiles: Int): Int = when (kind) {
        RememberedShelfKind.COLLECTION -> 0
        RememberedShelfKind.READING_LIST -> 1 + maxOf(collectionTiles, 1)
    }
}
