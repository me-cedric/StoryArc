package app.storyarc.core.persistence

import android.content.Context
import android.content.SharedPreferences
import app.storyarc.core.model.PublicationIdentity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Which server chapter a publication came from.
 *
 * The reader knows nothing about Kavita and should not: it opens a file. This is the note
 * the browser leaves behind so that, when the reader closes, the app can tell the server
 * where they got to.
 */
@Serializable
data class KavitaOrigin(
    val sourceId: String,
    val libraryId: Int,
    val seriesId: Int,
    val volumeId: Int,
    val chapterId: Int,
    /**
     * How many pages the server counts this chapter as having, or 0 when not known.
     *
     * What a reflowable position needs to become the page number Kavita's `progress`
     * route wants -- [KavitaExchange.pageNumber] converts a fraction with it. Zero for an
     * origin remembered before this field existed: kotlinx.serialization defaults a
     * missing key rather than losing the whole record, and zero reads the same as "this
     * chapter's length is not known", which is what a reflowable report already checks
     * for.
     */
    val pages: Int = 0,
)

/**
 * ADR-0006's first identity rule, built from what the browser already knows.
 *
 * Of the five things an origin holds, only two name the publication: the server it came
 * from and the chapter itself. A library and a series say where it sits on that server,
 * which moves when the server is reorganised.
 *
 * Null when [KavitaOrigin.sourceId] is not an identifier. The store scopes a server
 * identity to the source's own id, and inventing one would file two servers' chapter 42 as
 * one publication -- data loss in the one store this app promises never to lose, and
 * strictly worse than leaving them as two records.
 *
 * `"chapter:$chapterId"`, not the bare number -- the same form `KavitaContributor` and
 * `KavitaFind` build a chapter's identity with. A second spelling of one chapter's remote
 * id used to be two rows: the library row and the kept card filed under `"chapter:42"`, a
 * pull's progress under `"42"`, and `PublicationIdentity.matches` never saw the two as one
 * publication.
 */
val KavitaOrigin.serverIdentifier: PublicationIdentity.ServerIdentifier?
    get() = runCatching { UUID.fromString(sourceId) }.getOrNull()
        ?.let { PublicationIdentity.ServerIdentifier(it, "chapter:$chapterId") }

/**
 * One thing waiting to reach a server that was not there when it happened.
 *
 * A position, a deliberate mark, an append to one of the server's reading lists, or the
 * order a reader gave one of those lists. They are held together because they are the same
 * promise -- "this reaches the server when the server comes back" -- and a second queue
 * would be a second thing to forget to flush.
 */
@Serializable
data class KavitaUnsent(
    val origin: KavitaOrigin,
    val page: Int,
    /** Null for a position. True or false for a mark the reader made deliberately. */
    val mark: Boolean? = null,
    /** Set when this is an append to one of the server's reading lists, or an order for one. */
    val listId: Int? = null,
    /**
     * The chapters of [listId], in the order this device wants them.
     *
     * Set only for a reorder. `collections-and-reading-lists` makes a reading list's order
     * its meaning, so the order a reader made is written down before anything is sent: a
     * send that fails must cost them nothing.
     */
    val order: List<Int>? = null,
    /**
     * The server order this device had seen when [order] was made.
     *
     * `collections-and-reading-lists` task 7.4: before a held order is sent, the server's
     * current order is compared against this one. A mismatch means the server moved since
     * the reader dragged a row, and the held order is dropped rather than sent over it --
     * sending it would silently discard whatever changed it there. Null for an order held
     * before this existed, which sends exactly as it always did.
     */
    val orderBaseline: List<Int>? = null,
    /**
     * Set when this is a removal of one entry from [listId], a server reading list.
     *
     * The entry's own `readingListItemId` and its current position -- `removeFromList`
     * wants both, because Kavita's one documented route for this is shaped for moving an
     * entry (`UpdateReadingListPosition`) and not for dropping one. Null for everything that
     * is not this.
     */
    val removeItemId: Int? = null,
    val removeItemPosition: Int? = null,
    /**
     * Set when [listId] should be deleted outright rather than edited -- `true` for a
     * collection, `false` for a reading list. Null for every other kind of held write.
     */
    val deleteShelf: Boolean? = null,
) {
    /**
     * What makes two held items the same thing.
     *
     * The chapter alone is not enough: a position, a mark and a list append can all be
     * waiting for the same chapter, and they are three different promises. An order is a
     * fourth, and it belongs to the list rather than to a chapter -- one list has one wanted
     * order, and the latest one the reader made is the one that is true.
     *
     * An order names its server as well as its list. Every Kavita numbers its first reading
     * list 1, so two servers holding a list of the same number is the ordinary case, and a
     * key without the server would file both orders as one and lose the first.
     *
     * A position or a mark names its server too, for the same reason: two servers can each
     * hold a chapter numbered 12, and a key without the server would let one overwrite the
     * other's held entry.
     */
    val key: String get() = when {
        deleteShelf != null -> "delete:${origin.sourceId}:$listId:$deleteShelf"
        removeItemId != null -> "remove:${origin.sourceId}:$listId:$removeItemId"
        order != null -> "order:${origin.sourceId}:$listId"
        else -> listOf(origin.sourceId, origin.chapterId, listId, mark).joinToString(":")
    }
}

/**
 * The link between a local publication and its Kavita chapter, and what has not been sent.
 *
 * `kavita-server` requires a position to be "retried on the next successful connection if it
 * fails", which needs somewhere durable to keep it: a reader who finishes a chapter on a
 * train has closed the app long before the server is reachable again.
 */
class KavitaProgressStore internal constructor(
    private val preferences: SharedPreferences,
) {
    companion object {
        private const val NAME = "app.storyarc.kavita.progress"
        private const val ORIGINS = "origins"
        private const val UNSENT = "unsent"
        private const val CATALOG_ORIGINS = "catalogOrigins"

        fun open(context: Context): KavitaProgressStore =
            KavitaProgressStore(context.getSharedPreferences(NAME, Context.MODE_PRIVATE))

        private val json = Json { ignoreUnknownKeys = true }
    }

    /** Notes where a publication came from, replacing any earlier note for the same one. */
    fun remember(publicationId: String, origin: KavitaOrigin) {
        val all = origins() + (publicationId to origin)
        preferences.edit().putString(ORIGINS, encode(all)).apply()
    }

    /** Where a publication came from, or null when it did not come from a Kavita server. */
    fun origin(publicationId: String): KavitaOrigin? = origins()[publicationId]

    /**
     * Every publication kept from a Kavita server, by its stable id. A sync document leaves
     * their positions to Kavita: `library-sync` task 3.7.
     */
    fun rememberedPublications(): Set<String> = origins().keys

    /**
     * The publication one chapter was read as, if this device has ever opened it.
     *
     * The inverse of [remember], and what a pull needs: a server reports progress against a
     * chapter id, and the local store keys on the publication the reader opened. Without
     * this the two never meet and a merge silently matches nothing, which is worse than not
     * merging at all -- it looks like synchronisation and is not.
     *
     * Null for a chapter this device has not opened. `reading-progress` still wants that
     * position, but it belongs to a publication the library does not hold yet, and inventing
     * an identity for it would be inventing a reading.
     */
    fun publicationForChapter(chapterId: Int): String? =
        origins().entries.firstOrNull { it.value.chapterId == chapterId }?.key

    /**
     * Notes where a library row came from, without claiming the reader has opened it.
     *
     * A separate map from [remember], on purpose: that one is read by [publicationForChapter]
     * to answer "has this device opened this chapter", and a catalog note would answer yes
     * for every chapter a browse merely lists. Batched per call rather than per chapter — a
     * library refresh catalogues hundreds of them at once.
     */
    fun rememberCatalog(found: Map<String, KavitaOrigin>) {
        if (found.isEmpty()) return
        val all = catalogOrigins() + found
        preferences.edit().putString(CATALOG_ORIGINS, encode(all)).apply()
    }

    /** Where a library row came from, catalogued by a browse that never opened it. */
    fun catalogOrigin(publicationId: String): KavitaOrigin? = catalogOrigins()[publicationId]

    /**
     * The origin a write needs, for a row this device may only have seen in the library.
     *
     * Prefers what an open or a keep recorded — it alone carries the chapter's real page
     * count — and falls back to what a browse catalogued, which is enough to join a reading
     * list or send a mark even for a chapter nobody has opened yet.
     */
    fun resolvedOrigin(publicationId: String): KavitaOrigin? =
        origin(publicationId) ?: catalogOrigin(publicationId)

    /** Keeps a position that could not be sent. One per chapter: the latest page wins. */
    fun hold(unsent: KavitaUnsent) {
        val kept = unsent().filterNot { it.key == unsent.key } + unsent
        preferences.edit().putString(UNSENT, encodeUnsent(kept)).apply()
    }

    /** Everything still waiting for a server. */
    fun unsent(): List<KavitaUnsent> =
        preferences.getString(UNSENT, null)
            ?.let { runCatching { json.decodeFromString<List<KavitaUnsent>>(it) }.getOrNull() }
            ?: emptyList()

    /** How many plain reading positions wait for a server; a mark, a list edit and the rest are not. */
    fun heldPositions(): Int = unsent().count { it.mark == null && it.listId == null }

    /**
     * Drops the records that reached the server.
     *
     * Matched whole rather than by key. A flush reads what is waiting, sends it, and comes
     * back later; anything the reader wrote down while it ran carries the same key and is a
     * different promise, so dropping by key would throw away an edit nothing had sent.
     */
    fun sent(delivered: List<KavitaUnsent>) {
        val kept = unsent().filterNot { it in delivered }
        preferences.edit().putString(UNSENT, encodeUnsent(kept)).apply()
    }

    /**
     * Drops the held entry for one key, if there is one.
     *
     * Called after a report reaches the server outright, on the same connection the reader
     * is reading over. Without this, a page held earlier while offline stays queued under
     * the same key, and the next flush sends that older page and moves the server back.
     */
    fun drop(key: String) {
        val kept = unsent().filterNot { it.key == key }
        preferences.edit().putString(UNSENT, encodeUnsent(kept)).apply()
    }

    private fun origins(): Map<String, KavitaOrigin> =
        preferences.getString(ORIGINS, null)
            ?.let {
                runCatching { json.decodeFromString<Map<String, KavitaOrigin>>(it) }.getOrNull()
            }
            ?: emptyMap()

    private fun catalogOrigins(): Map<String, KavitaOrigin> =
        preferences.getString(CATALOG_ORIGINS, null)
            ?.let {
                runCatching { json.decodeFromString<Map<String, KavitaOrigin>>(it) }.getOrNull()
            }
            ?: emptyMap()

    private fun encode(value: Map<String, KavitaOrigin>): String = json.encodeToString(value)

    private fun encodeUnsent(value: List<KavitaUnsent>): String = json.encodeToString(value)
}
