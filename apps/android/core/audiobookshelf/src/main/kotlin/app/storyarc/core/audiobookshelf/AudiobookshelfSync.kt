package app.storyarc.core.audiobookshelf

import app.storyarc.core.model.AudiobookshelfAccount
import app.storyarc.core.model.ProgressMergeOutcome
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pull on open and push on save, for a downloaded Audiobookshelf book. iOS's `AudiobookshelfSync`
 * is the same set of rules.
 */
object AudiobookshelfSync {
    /** The pull holds the opening of a book, so it is short. */
    const val PULL_TIMEOUT_MILLIS = 4_000L

    private data class Answer(val progress: AbsProgress?)

    /** What a pull settled: the record to save, if any, and whether the server answered at all. */
    data class Pulled(val save: ReadingProgress?, val answered: Boolean)

    /** The record to save after the server said [remote], or null to leave the local one. Pure. */
    fun settle(
        remote: AbsProgress?,
        local: ReadingProgress?,
        identity: PublicationIdentity,
        partSeconds: List<Double>,
    ): ReadingProgress? {
        if (remote == null) return null
        if (local == null) {
            return ReadingProgress(
                identity = identity,
                position = AudiobookshelfProgress.position(remote.currentTime, partSeconds),
                isFinished = remote.isFinished,
                finishedAtEpochMillis = if (remote.isFinished) remote.lastUpdate else null,
                updatedAtEpochMillis = remote.lastUpdate,
            ).let { it.copy(syncedPosition = it.position) }
        }
        return when (val outcome = AudiobookshelfProgress.merge(remote, local, partSeconds)) {
            is ProgressMergeOutcome.AdoptRemote -> outcome.progress.let { it.copy(syncedPosition = it.position) }
            is ProgressMergeOutcome.Conflict -> outcome.resolved.let { it.copy(syncedPosition = it.position) }
            is ProgressMergeOutcome.KeepLocalAndPush -> null
        }
    }

    /**
     * Asks the server for its position, for at most [PULL_TIMEOUT_MILLIS]. A failed or late answer is
     * `answered = false`, and playback goes on from the local position.
     */
    suspend fun pull(
        client: AudiobookshelfClient,
        account: AudiobookshelfAccount,
        origin: AbsOrigin,
        identity: PublicationIdentity,
        local: ReadingProgress?,
    ): Pulled {
        val answer = withTimeoutOrNull(PULL_TIMEOUT_MILLIS) {
            try {
                Answer(client.progress(account, origin.itemId))
            } catch (_: AbsError) {
                null
            }
        } ?: return Pulled(null, answered = false)
        return Pulled(settle(answer.progress, local, identity, origin.partSeconds), answered = true)
    }

    /**
     * Whether a saved position may go. The store keeps finished sticky, so a listener who plays a
     * finished book again saves start positions that say unfinished, and sending one would erase
     * the finished flag on the server.
     */
    fun mayPush(record: ReadingProgress, stored: ReadingProgress?): Boolean =
        record.isFinished || stored?.isFinished != true

    /**
     * Sends a saved position. False when it did not go; the next save sends again. Only a
     * listening position is sent, since the server's one number is seconds into the book.
     */
    suspend fun push(
        client: AudiobookshelfClient,
        account: AudiobookshelfAccount,
        origin: AbsOrigin,
        record: ReadingProgress,
    ): Boolean {
        val position = record.position as? ReadingPosition.Listening ?: return false
        val total = origin.partSeconds.sum()
        val seconds = AudiobookshelfProgress.seconds(position, origin.partSeconds)
        return try {
            client.push(account, origin.itemId, seconds, total, record.isFinished)
            true
        } catch (_: AbsError) {
            false
        }
    }
}

/**
 * Which books may push in this session. A book opened with no local record and no server answer
 * has only a start position, and sending that would replace the server's real one.
 */
class AudiobookshelfPushGate {
    private val open = mutableSetOf<String>()

    fun opened(publicationId: String, hadLocalRecord: Boolean, pullAnswered: Boolean) {
        if (hadLocalRecord || pullAnswered) open += publicationId else open -= publicationId
    }

    fun mayPush(publicationId: String): Boolean = publicationId in open
}
