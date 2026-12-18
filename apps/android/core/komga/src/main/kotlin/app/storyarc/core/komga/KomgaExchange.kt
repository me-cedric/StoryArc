package app.storyarc.core.komga

import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress

/** What to write for one position: a page counted from 1, or only the read state. */
data class KomgaWrite(val page: Int?, val completed: Boolean)

/**
 * How a local position and Komga's `page` and `completed` stand for one another. Pure, so both
 * platforms assert the same cases without a server. iOS's `KomgaExchange` is the same.
 */
object KomgaExchange {
    /** What to write for a position, or null when there is nothing to say. */
    fun write(position: ReadingPosition, isFinished: Boolean, pages: Int): KomgaWrite? = when (position) {
        is ReadingPosition.Page -> {
            val count = if (pages > 0) pages else position.total
            if (count <= 0) {
                if (isFinished) KomgaWrite(null, true) else null
            } else {
                val page = position.index.coerceIn(0, count - 1) + 1
                KomgaWrite(page, isFinished || page >= count)
            }
        }
        is ReadingPosition.Reflowable, is ReadingPosition.Listening ->
            if (isFinished) KomgaWrite(null, true) else null
    }

    /** The position Komga's page describes, in the form the local record already has. */
    fun position(readingTo: Int, pages: Int, like: ReadingPosition?): ReadingPosition {
        val paged: ReadingPosition = if (pages > 0) {
            ReadingPosition.Page((readingTo - 1).coerceIn(0, pages - 1), pages)
        } else {
            ReadingPosition.Page(0, 0)
        }
        return if (like is ReadingPosition.Reflowable) ReadingPosition.Reflowable(paged.fraction, locator = "") else paged
    }

    /**
     * The position to record for a book about to be opened for the first time, or null. Only a
     * first open is seeded, so what a reader left on this device is never replaced.
     */
    fun openSeed(page: Int, pages: Int, existing: ReadingProgress?, reflowable: Boolean = false): ReadingPosition? {
        if (existing != null || page <= 0 || pages <= 0) return null
        val paged = position(page, pages, like = null)
        return if (reflowable) ReadingPosition.Reflowable(paged.fraction, locator = "") else paged
    }

    /**
     * The record to file before a book is opened for the first time, or null. A book the server
     * calls completed is filed finished at its last page: left unfiled, closing it would write
     * page one with `completed: false` and mark it unread on the server.
     */
    fun openSeedRecord(
        identity: PublicationIdentity,
        page: Int,
        pages: Int,
        completed: Boolean,
        existing: ReadingProgress?,
        reflowable: Boolean = false,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): ReadingProgress? {
        val position = openSeed(if (completed) pages else page, pages, existing, reflowable) ?: return null
        return settled(
            ReadingProgress(
                identity, position, isFinished = completed,
                finishedAtEpochMillis = if (completed) nowEpochMillis else null,
                updatedAtEpochMillis = nowEpochMillis,
            ),
        )
    }

    /** The record a server has just taken this position from, or agreed it with. */
    fun settled(record: ReadingProgress): ReadingProgress = record.copy(syncedPosition = record.position)
}
