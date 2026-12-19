package app.storyarc.core.komga

import app.storyarc.core.model.ProgressPull
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingProgress
import app.storyarc.core.persistence.KomgaOrigin
import app.storyarc.core.persistence.KomgaProgressStore
import app.storyarc.core.persistence.KomgaUnsent
import app.storyarc.core.persistence.ProgressStore
import app.storyarc.core.persistence.serverIdentifier

/**
 * Telling a Komga server where the reader got to, and taking what other devices read.
 *
 * `komga-server`: the position is sent when the reader leaves, a failed send is held and retried
 * on the next successful connection, and a refresh merges what other devices wrote by the rules
 * of `reading-progress`. iOS's `KomgaSync` is the same set of operations.
 */
object KomgaSync {

    /**
     * Sends one write, keeping it for later when the server is not there.
     *
     * A success drops any write held earlier for the same book: this one is the truth now, and an
     * older held page would be the next flush's to send and move the server back.
     */
    suspend fun report(
        held: KomgaUnsent,
        address: KomgaAddress?,
        store: KomgaProgressStore,
        progress: ProgressStore? = null,
    ) {
        if (address == null) return store.hold(held)
        if (runCatching { send(KomgaClient(address), held) }.isSuccess) {
            store.drop(held.key)
            stampSynced(held, store, progress)
        } else {
            store.hold(held)
        }
    }

    /**
     * Sends everything held for one server. What still fails stays held: a server that is down now
     * was down when the book was read. Returns what the server took.
     */
    suspend fun flush(
        sourceId: String,
        address: KomgaAddress,
        store: KomgaProgressStore,
        progress: ProgressStore? = null,
    ): List<KomgaUnsent> {
        val waiting = store.unsent().filter { it.origin.sourceId == sourceId }
        if (waiting.isEmpty()) return emptyList()
        val client = KomgaClient(address)
        val delivered = mutableListOf<KomgaUnsent>()
        for (held in waiting) {
            try {
                send(client, held)
                delivered += held
            } catch (_: KomgaError.RouteMissing) {
                // A server without the route can never take it: holding it would resend for ever.
                delivered += held
            } catch (_: Exception) {
                continue
            }
        }
        store.sent(delivered)
        delivered.forEach { stampSynced(it, store, progress) }
        return delivered
    }

    /** Reports what the reader recorded for a book, when there is something Komga can take. */
    suspend fun reportPosition(
        recorded: ReadingProgress,
        origin: KomgaOrigin,
        address: KomgaAddress?,
        store: KomgaProgressStore,
        progress: ProgressStore? = null,
    ) {
        val body = KomgaExchange.write(recorded.position, recorded.isFinished, origin.pages) ?: return
        report(KomgaUnsent(origin, body.page, body.completed), address, store, progress)
    }

    /** The write a held entry stands for. */
    suspend fun send(client: KomgaClient, held: KomgaUnsent) {
        val book = held.origin.bookId
        when {
            held.unread -> client.markUnread(book)
            held.page != null -> client.setProgress(book, held.page!!, held.completed ?: false)
            held.completed == true -> client.markRead(book)
        }
    }

    private suspend fun stampSynced(held: KomgaUnsent, store: KomgaProgressStore, progress: ProgressStore?) {
        if (held.page == null || progress == null) return
        val existing = store.publicationForBook(held.origin.bookId, held.origin.sourceId)
            ?.let { progress.progressForStableId(it) }
            ?: held.origin.serverIdentifier?.let { progress.progress(PublicationIdentity(serverIdentifier = it)) }
            ?: return
        progress.save(KomgaExchange.settled(existing))
    }

    /**
     * Takes what the server says other devices have read, for the books of one listing that this
     * device has opened, and merges it in by [ProgressPull].
     *
     * A book this device never opened is skipped: the position is real and the publication is not,
     * and inventing an identity for it would be inventing a reading.
     */
    suspend fun pull(
        books: List<KomgaBook>,
        sourceId: String,
        address: KomgaAddress?,
        store: KomgaProgressStore,
        progress: ProgressStore,
    ): List<ProgressPull.Conflict> {
        val remote = mutableListOf<ReadingProgress>()
        val local = mutableMapOf<String, ReadingProgress>()
        val origins = mutableMapOf<String, KomgaOrigin>()
        for (book in books) {
            val server = book.readProgress ?: continue
            val id = store.publicationForBook(book.id, sourceId) ?: continue
            val origin = store.origin(id) ?: continue
            val held = progress.progressForStableId(id)
                ?: origin.serverIdentifier?.let { progress.progress(PublicationIdentity(serverIdentifier = it)) }
                ?: continue
            val key = held.identity.stableId
            local[key] = held
            origins[key] = origin
            val now = System.currentTimeMillis()
            // The server's own finished state, not the local one copied forward: the merge's
            // "either side finished wins" rule must see a server that finished a book this device had not.
            remote += held.copy(
                position = KomgaExchange.position(server.page, maxOf(book.media.pagesCount, origin.pages), held.position),
                isFinished = server.completed,
                finishedAtEpochMillis = if (server.completed && !held.isFinished) now else held.finishedAtEpochMillis,
                updatedAtEpochMillis = now,
            )
        }

        val pull = ProgressPull.merging(remote) { local[it.stableId] }
        val owing = pull.toPush.map { it.identity.stableId }.toSet()
        // A record still owed is written as it stands and stamped once the server took it.
        for (record in pull.toSave) {
            val stillOwed = record.identity.stableId in owing
            progress.save(if (stillOwed) record else KomgaExchange.settled(record))
            // The server's position was kept, so an older held page is stale: sending it would
            // move the server back, and the stamp above would hide that.
            if (!stillOwed) origins[record.identity.stableId]?.let { store.drop(KomgaUnsent(it).key) }
        }
        for (record in pull.toPush) {
            val origin = origins[record.identity.stableId] ?: continue
            val body = KomgaExchange.write(record.position, record.isFinished, origin.pages) ?: continue
            report(KomgaUnsent(origin, body.page, body.completed), address, store, progress)
        }
        if (address != null) flush(sourceId, address, store, progress)
        return pull.conflicts
    }
}
