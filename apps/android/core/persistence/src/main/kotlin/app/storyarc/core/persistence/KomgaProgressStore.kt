package app.storyarc.core.persistence

import android.content.Context
import android.content.SharedPreferences
import app.storyarc.core.model.PublicationIdentity
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Which Komga book a publication came from. The reader knows nothing about Komga: it opens a
 * file. This is the note the browser leaves, so the app can tell the server where the reader
 * got to. iOS's `KomgaOrigin` is the same record.
 */
@Serializable
data class KomgaOrigin(
    val sourceId: String,
    val bookId: String,
    /** How many pages Komga counts, or 0 when it did not say. A reflowable book exchanges only `completed`. */
    val pages: Int = 0,
)

val KomgaOrigin.serverIdentifier: PublicationIdentity.ServerIdentifier?
    get() = runCatching { UUID.fromString(sourceId) }.getOrNull()
        ?.let { PublicationIdentity.ServerIdentifier(it, "book:$bookId") }

/** A write Komga has not taken yet. One per book: the latest wins. */
@Serializable
data class KomgaUnsent(
    val origin: KomgaOrigin,
    /** The page to write, counted from 1. Null when only the read state is written. */
    val page: Int? = null,
    /** True or false writes the read state. Null leaves it as the server has it. */
    val completed: Boolean? = null,
    /** Drops the progress, which is how a book is marked unread. */
    val unread: Boolean = false,
) {
    val key: String get() = "${origin.sourceId}:${origin.bookId}"
}

/**
 * The link between a local publication and its Komga book, and what has not been sent.
 *
 * A failed push is queued and retried on the next successful connection, which needs somewhere
 * durable: a reader who finishes a book on a train has closed the app long before the server is
 * reachable again. iOS's `KomgaProgressStore` is the same store.
 */
class KomgaProgressStore internal constructor(private val preferences: SharedPreferences) {
    companion object {
        private const val NAME = "app.storyarc.komga.progress"
        private const val ORIGINS = "origins"
        private const val UNSENT = "unsent"

        fun open(context: Context): KomgaProgressStore =
            KomgaProgressStore(context.getSharedPreferences(NAME, Context.MODE_PRIVATE))

        private val json = Json { ignoreUnknownKeys = true }
    }

    fun remember(publicationId: String, origin: KomgaOrigin) {
        preferences.edit().putString(ORIGINS, json.encodeToString(origins() + (publicationId to origin))).apply()
    }

    fun origin(publicationId: String): KomgaOrigin? = origins()[publicationId]

    /**
     * Where a publication came from, by the book it names when its own id has no note: a library
     * row has the server's id, and the note was filed under the kept file's.
     */
    fun origin(identity: PublicationIdentity): KomgaOrigin? =
        origin(identity.stableId)
            ?: identity.serverIdentifier?.let { server -> origins().values.firstOrNull { it.serverIdentifier == server } }

    /** The publication one book was opened as on this device, if it ever was. */
    fun publicationForBook(bookId: String, sourceId: String): String? =
        origins().entries.firstOrNull { it.value.bookId == bookId && it.value.sourceId == sourceId }?.key

    /** Every publication kept from a Komga server. A sync document leaves their positions to Komga. */
    fun rememberedPublications(): Set<String> = origins().keys

    /** Forgets what a source's books were, when the source is removed. */
    fun forget(sourceId: String) {
        val kept = origins().filterValues { it.sourceId != sourceId }
        preferences.edit().putString(ORIGINS, json.encodeToString(kept)).apply()
        write(unsent().filter { it.origin.sourceId != sourceId })
    }

    fun hold(held: KomgaUnsent) = write(unsent().filter { it.key != held.key } + held)

    fun unsent(): List<KomgaUnsent> =
        preferences.getString(UNSENT, null)
            ?.let { runCatching { json.decodeFromString<List<KomgaUnsent>>(it) }.getOrNull() }
            ?: emptyList()

    /** Drops what reached the server. Matched whole: a write made while a flush ran is another promise. */
    fun sent(delivered: List<KomgaUnsent>) = write(unsent().filterNot { it in delivered })

    /** Drops the held write for one book, after a report reached the server outright. */
    fun drop(key: String) = write(unsent().filterNot { it.key == key })

    private fun origins(): Map<String, KomgaOrigin> =
        preferences.getString(ORIGINS, null)
            ?.let { runCatching { json.decodeFromString<Map<String, KomgaOrigin>>(it) }.getOrNull() }
            ?: emptyMap()

    private fun write(value: List<KomgaUnsent>) {
        preferences.edit().putString(UNSENT, json.encodeToString(value)).apply()
    }
}
