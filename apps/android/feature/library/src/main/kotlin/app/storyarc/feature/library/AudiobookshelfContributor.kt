package app.storyarc.feature.library

import app.storyarc.core.audiobookshelf.AbsItem
import app.storyarc.core.audiobookshelf.AudiobookshelfClient
import app.storyarc.core.model.AudiobookshelfAccount
import app.storyarc.core.model.MetadataOrigin
import app.storyarc.core.model.Publication
import app.storyarc.core.model.PublicationFormat
import app.storyarc.core.model.PublicationIdentity
import java.util.UUID

/**
 * What an Audiobookshelf server puts in the library.
 *
 * A book is the publication. The first read is the first [FIRST_SLICE] books of the server's
 * book libraries, in the server's own order; the rest stays reachable through the server's
 * own browser. iOS's `AudiobookshelfContributor` is its twin.
 */
internal object AudiobookshelfContributor {

    /** How many books the first read of a server takes, over all its libraries. */
    const val FIRST_SLICE = 50

    suspend fun slice(sourceId: UUID, account: AudiobookshelfAccount, client: AudiobookshelfClient): SourceSlice {
        val found = mutableListOf<Publication>()
        var holdsMore = false
        var failure: Throwable? = null
        var asked = 0
        var failed = 0
        for (library in client.libraries(account)) {
            val room = FIRST_SLICE - found.size
            if (room <= 0) {
                holdsMore = true
                break
            }
            // A library that cannot be read is skipped rather than failing the round.
            asked += 1
            val page = runCatching { client.items(account, library.id, size = room) }
                .onFailure { failed += 1; failure = failure ?: it }
                .getOrNull() ?: continue
            found += page.results.map { publication(sourceId, it) }
            holdsMore = holdsMore || page.total > page.results.size
        }
        // Every library refusing is the server failing, not an empty shelf.
        failure?.takeIf { failed == asked }?.let { throw it }
        return SourceSlice(found, holdsMore)
    }

    /**
     * One book as a row in the library. No path: nothing is on disk, so the row needs its source.
     * The identity is the one `AudiobookshelfOpening` gives the downloaded folder.
     */
    fun publication(sourceId: UUID, item: AbsItem): Publication = Publication(
        identity = PublicationIdentity(
            serverIdentifier = PublicationIdentity.ServerIdentifier(sourceId, "abs:${item.id}"),
        ),
        format = PublicationFormat.AUDIO_FOLDER,
        displayTitle = item.title,
        authors = listOfNotNull(item.author),
        origin = MetadataOrigin.AUTHORITATIVE,
        sourceId = sourceId,
    )
}
