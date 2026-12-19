package app.storyarc.core.komga

import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.persistence.KomgaProgressStore
import app.storyarc.core.persistence.ProgressStore
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pull on open and push on close for a Komga book that the library opens, as the browser's
 * opening does for one it opens itself. iOS's `KomgaSession` is the same rule set.
 *
 * A book opened here is closed to pushes until the server has answered for it: a write sent before
 * that could move the server back. Until then a close is held, and the next answered pull sends it,
 * or drops it when the server is further. A book that this session never opened is not gated.
 */
class KomgaSession(private val pullMillis: Long = 4_000) {
    private val waiting: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Asks the server where the reader got to and merges it in. The gate opens on an answer. */
    suspend fun opened(
        identity: PublicationIdentity,
        address: KomgaAddress?,
        store: KomgaProgressStore,
        progress: ProgressStore,
    ) {
        val origin = store.origin(identity) ?: return
        waiting += origin.bookId
        if (address == null) return
        val book = withTimeoutOrNull(pullMillis) { runCatching { KomgaClient(address).book(origin.bookId) }.getOrNull() }
            ?: return
        KomgaSync.pull(listOf(book), origin.sourceId, address, store, progress)
        waiting -= origin.bookId
    }

    /** Sends where the reader stopped, or holds it while the book's pull is unanswered. */
    suspend fun closed(
        identity: PublicationIdentity,
        address: KomgaAddress?,
        store: KomgaProgressStore,
        progress: ProgressStore,
    ) {
        val origin = store.origin(identity) ?: return
        val recorded = progress.progress(identity) ?: return
        KomgaSync.reportPosition(
            recorded, origin, address.takeUnless { origin.bookId in waiting }, store, progress,
        )
    }
}
