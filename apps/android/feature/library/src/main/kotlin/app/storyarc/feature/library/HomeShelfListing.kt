package app.storyarc.feature.library

import app.storyarc.core.kavita.KavitaReadingListItem
import app.storyarc.core.kavita.KavitaSeries
import app.storyarc.core.model.PinnedShelves
import app.storyarc.core.model.Publication
import app.storyarc.core.model.RememberedShelf
import app.storyarc.core.model.RememberedShelfKind
import app.storyarc.core.model.ShelfPin
import app.storyarc.core.model.Shelves
import java.util.UUID

/** Where a card on the home surface leads. */
sealed interface HomeShelfDestination {

    /** A shelf the reader made here. Its own detail screen, as from the shelves screen. */
    data class OnDevice(val id: UUID) : HomeShelfDestination

    /**
     * A shelf a server defined. The record is what opens it again, because the server's own
     * numbering is the only name it has.
     */
    data class OnServer(val shelf: RememberedShelf) : HomeShelfDestination
}

/**
 * One shelf as the home surface names it.
 *
 * Deliberately not a [app.storyarc.core.model.PublicationCollection] or a
 * [app.storyarc.core.model.ReadingList]: the home surface lists both kinds and a server's as
 * well, and the three carry different amounts of truth. What they have in common is a name,
 * some artwork and somewhere to go, which is exactly this.
 */
data class HomeShelfSummary(
    val kind: RememberedShelfKind,
    val name: String,
    /**
     * How many publications are in it, or null for a server's shelf whose size this device
     * does not know. Null draws no count rather than a zero that would be a lie.
     */
    val count: Int?,
    /** The source's name, or null for a shelf the reader made here. */
    val sourceName: String?,
    /**
     * The publications behind the composite, in the order they are drawn.
     *
     * Resolved here rather than left as identities, so the card can load artwork through the
     * home surface's own `cover` lambda and this file stays the only place that knows which
     * four a shelf stands on. A member this device does not hold is left out, which is the one
     * place the home surface's composite is narrower than the shelves screen's: that one keeps
     * the identity and blanks its quadrant. A remembered shelf has no local members at all, so
     * its list is empty and its card is the cover-shaped blank.
     */
    val tiles: List<Publication>,
    /**
     * How many of an ordered shelf's entries are behind the reader. Null for a collection,
     * which has no order and therefore no position in one -- and which is what makes the two
     * kinds tell apart on a card as well as in a heading.
     */
    val finished: Int?,
    val destination: HomeShelfDestination,
) {

    /**
     * How far through the shelf the reader is, nought to one, or null where there is no order
     * to be part-way through. Counted rather than stored, so the rail and the count under the
     * name cannot disagree.
     */
    val fraction: Float?
        get() {
            val done = finished ?: return null
            val total = count ?: return null
            return if (total <= 0) 0f else done.toFloat() / total
        }

    /** Stable across a rename and unique across the two kinds and the two origins. */
    val key: String
        get() = when (val where = destination) {
            is HomeShelfDestination.OnDevice -> "local:${where.id}"
            is HomeShelfDestination.OnServer -> where.shelf.key
        }

    /**
     * How the reader pins this card, whichever of the three kinds of shelf it stands for.
     *
     * One answer for all three is what lets `home-screen`'s "ahead of the unpinned ones" be
     * one ordering over the whole half rather than one over the reader's shelves and another
     * over the servers' -- which is how a pinned server shelf came to sit behind every local
     * one, whatever the reader did.
     */
    val pin: ShelfPin
        get() = when (val where = destination) {
            is HomeShelfDestination.OnDevice ->
                if (kind == RememberedShelfKind.COLLECTION) {
                    ShelfPin.Collection(where.id)
                } else {
                    ShelfPin.ReadingListPin(where.id)
                }
            is HomeShelfDestination.OnServer -> where.shelf.pin
        }
}

/**
 * The reader's shelves, as two shelves of the home surface.
 *
 * `collections-and-reading-lists`, *Shelves on the home surface*: two and not one, because a
 * reading list is ordered and a collection is not, and because merging them would need a name
 * for a merged idea that neither platform ships. Each half is drawn only when it holds
 * something, so a reader with collections and no lists meets one heading.
 */
data class HomeShelfListing(
    val collections: List<HomeShelfSummary> = emptyList(),
    val lists: List<HomeShelfSummary> = emptyList(),
) {
    val isEmpty: Boolean get() = collections.isEmpty() && lists.isEmpty()
}

/**
 * Assembles [HomeShelfListing] out of local curation alone.
 *
 * Pure, and asserted on a plain JVM the way [HomeShelves] is. **Nothing here reaches a
 * source.** `home-screen` requires the home surface to render "with the same shelves in the
 * same order as when the sources are up", so a server's shelf arrives as a [RememberedShelf]
 * -- a record of what that server last answered -- rather than as a request.
 *
 * iOS's `HomeShelfListing` is the same assembly.
 */
object HomeShelfIndex {

    /**
     * @param openableSources the sources the app can actually open right now, by id, with the
     *   name to label them by. A remembered shelf whose source is not here is left out: the
     *   source has been removed, or has lost the key its shelf would need, and a card that
     *   cannot lead anywhere is worse than no card. The record itself is left alone -- writing
     *   to storage while drawing turns a redraw into a write.
     * @param finished which publications are read, for a reading list's position.
     * @param pinned the reader's own order: pinned shelves lead each half, stable within both
     *   groups, by the one rule [PinnedShelves.ordering] already applies on the shelves screen.
     */
    fun assemble(
        shelves: Shelves,
        publications: List<Publication>,
        remembered: List<RememberedShelf> = emptyList(),
        openableSources: Map<UUID, String> = emptyMap(),
        finished: Set<String> = emptySet(),
        pinned: PinnedShelves = PinnedShelves(),
    ): HomeShelfListing {
        val byId = publications.associateBy { it.id }
        val tiles: (List<String>) -> List<Publication> = { ids -> ids.mapNotNull { byId[it] } }

        val collections = shelves.collections
            .map { collection ->
                HomeShelfSummary(
                    kind = RememberedShelfKind.COLLECTION,
                    name = collection.name,
                    count = collection.members.size,
                    sourceName = collection.origin.sourceId?.let { openableSources[it] },
                    tiles = tiles(shelfTiles(collection)),
                    finished = null,
                    destination = HomeShelfDestination.OnDevice(collection.id),
                )
            }

        val lists = shelves.lists
            .map { list ->
                HomeShelfSummary(
                    kind = RememberedShelfKind.READING_LIST,
                    name = list.name,
                    count = list.entries.size,
                    sourceName = list.origin.sourceId?.let { openableSources[it] },
                    tiles = tiles(shelfTiles(list)),
                    finished = list.position { it in finished },
                    destination = HomeShelfDestination.OnDevice(list.id),
                )
            }

        val server = remembered
            .filter { it.sourceId in openableSources }
            .map { shelf ->
                HomeShelfSummary(
                    kind = shelf.kind,
                    name = shelf.title,
                    count = shelf.count,
                    sourceName = openableSources[shelf.sourceId],
                    tiles = emptyList(),
                    finished = shelf.finished,
                    destination = HomeShelfDestination.OnServer(shelf),
                )
            }

        // Ordered once, over the whole half. A server's shelf takes the same pin a local one
        // does -- `collections-and-reading-lists` calls it "the same kind of object" -- so
        // `home-screen`'s "ahead of the unpinned ones" has to reach across the join rather
        // than sort each side and then staple the servers' on the end.
        return HomeShelfListing(
            collections = pinned.ordering(
                collections + server.filter { it.kind == RememberedShelfKind.COLLECTION },
            ) { it.pin },
            lists = pinned.ordering(
                lists + server.filter { it.kind == RememberedShelfKind.READING_LIST },
            ) { it.pin },
        )
    }

    /**
     * What a fetch found, as the record to write down.
     *
     * The whole record, replacing whatever was there: the fetch asks every configured server,
     * so its answer is the complete set and a merge would only keep shelves that have since
     * been deleted on a server. Pure so a test can assert that, which is the half a screen
     * cannot show.
     *
     * A shelf that is still there keeps the count and the finished position its home card
     * cached in [previous]. Without that, each visit to the shelves screen would erase them.
     */
    fun remembering(fetched: List<ServerShelf>, previous: List<RememberedShelf> = emptyList()): List<RememberedShelf> {
        val cached = previous.associateBy { it.key }
        return fetched.mapNotNull { shelf ->
            val source = runCatching { UUID.fromString(shelf.server.id) }.getOrNull()
                ?: return@mapNotNull null
            val found = RememberedShelf(
                kind = if (shelf.isList) {
                    RememberedShelfKind.READING_LIST
                } else {
                    RememberedShelfKind.COLLECTION
                },
                sourceId = source,
                serverId = shelf.id,
                title = shelf.title,
            )
            cached[found.key]?.let { found.counted(it.count, it.finished) } ?: found
        }
    }

    /**
     * One source's answer, folded into the record: the rule a Kavita read follows.
     *
     * Per source and per kind, because a read covers one server and each request can fail on
     * its own. A kind that [collections] or [lists] answered replaces this source's shelves of
     * that kind, answering with nothing included. A kind that is null did not answer and
     * leaves what was remembered, which is what keeps the Home shelves of a reader who is
     * offline. Every other source's shelves pass through unchanged.
     */
    fun remembering(
        source: UUID,
        collections: List<ServerShelf>?,
        lists: List<ServerShelf>?,
        previous: List<RememberedShelf>,
    ): List<RememberedShelf> {
        var result = previous
        for ((kind, answer) in listOf(
            RememberedShelfKind.COLLECTION to collections,
            RememberedShelfKind.READING_LIST to lists,
        )) {
            if (answer == null) continue
            val mine = { shelf: RememberedShelf -> shelf.sourceId == source && shelf.kind == kind }
            result = result.filterNot(mine) + remembering(answer, result.filter(mine))
        }
        return result
    }
}

/**
 * A reading list with its entry count, and the entries the server reports as finished. The
 * tally is [ServerListProgress.summary], the one the list's own screen states.
 */
fun RememberedShelf.counted(items: List<KavitaReadingListItem>): RememberedShelf =
    counted(items.size, ServerListProgress.summary(items.map { it.pagesRead to it.pagesTotal })?.finished)

/** A collection with its series count. A collection has no order, so it has no position. */
@JvmName("countedSeries")
fun RememberedShelf.counted(series: List<KavitaSeries>): RememberedShelf = counted(series.size, null)
