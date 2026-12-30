package app.storyarc.feature.library

import app.storyarc.core.model.Publication
import java.util.UUID

/**
 * Puts one slice of a server's series on the shelf as soon as it is read.
 *
 * The shelf is arranged by the library's own sort on every [LibraryViewModel.rebuild], so a
 * row's place never depends on which slice brought it.
 */
internal fun LibraryViewModel.adoptSlice(rows: List<Pair<Publication, UUID>>) {
    if (rows.isEmpty()) return
    rows.forEach { (publication, sourceId) -> adopt(publication, sourceId) }
    rebuild()
}
