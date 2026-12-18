package app.storyarc.core.audiobookshelf

import app.storyarc.core.model.ProgressMerge
import app.storyarc.core.model.ProgressMergeOutcome
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress

/**
 * The two-way translation between a [ReadingPosition.Listening] and the server's one number: seconds
 * from the start of the book. iOS's `AudiobookshelfProgress` mirrors it.
 */
object AudiobookshelfProgress {

    /** Seconds from the start of the book, given the length of each part in seconds. */
    fun seconds(position: ReadingPosition.Listening, partSeconds: List<Double>): Double {
        val before = partSeconds.take(position.part.coerceIn(0, partSeconds.size)).sum()
        return before + position.offsetMillis / 1000.0
    }

    /** The part and the offset that hold [seconds]. Past the end clamps to the end of the last part. */
    fun position(seconds: Double, partSeconds: List<Double>): ReadingPosition.Listening {
        val count = partSeconds.size
        var left = seconds.coerceAtLeast(0.0)
        for ((index, length) in partSeconds.withIndex()) {
            if (left < length || index == count - 1) {
                val within = left.coerceAtMost(length)
                return ReadingPosition.Listening(index, count, Math.round(within * 1000), Math.round(length * 1000))
            }
            left -= length
        }
        return ReadingPosition.Listening(0, 0, 0, null)
    }

    /**
     * ADR-0006's table, applied to what the server said. The remote record wears the local
     * identity. A server record has a finished flag, so it is carried.
     */
    fun merge(remote: AbsProgress, into: ReadingProgress, partSeconds: List<Double>): ProgressMergeOutcome {
        if (into.position !is ReadingPosition.Listening) return ProgressMergeOutcome.KeepLocalAndPush(into)
        val said = into.copy(
            position = position(remote.currentTime, partSeconds),
            isFinished = remote.isFinished,
            finishedAtEpochMillis = if (remote.isFinished) remote.lastUpdate else null,
        )
        return ProgressMerge.merge(local = into, remote = said)
    }
}
