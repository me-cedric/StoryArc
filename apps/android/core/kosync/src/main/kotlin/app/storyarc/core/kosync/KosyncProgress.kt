package app.storyarc.core.kosync

import app.storyarc.core.model.ProgressMerge
import app.storyarc.core.model.ProgressMergeOutcome
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What a kosync server holds for one book. */
data class KosyncRemote(
    val document: String,
    val progress: String,
    val percentage: Double,
    val device: String,
    val deviceId: String,
) {
    companion object {
        /**
         * A record, or null for an answer with no percentage. The server answers a book it has
         * never seen with an empty object, so a missing field means "no record", not an error.
         */
        fun parse(body: String): KosyncRemote? {
            val json = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
            val percentage = json["percentage"]?.jsonPrimitive?.doubleOrNull ?: return null
            fun text(name: String) = json[name]?.jsonPrimitive?.content ?: ""
            return KosyncRemote(text("document"), text("progress"), percentage, text("device"), text("device_id"))
        }
    }
}

/**
 * The two-way translation between a [ReadingPosition] and KOReader's progress string and
 * percentage. Pure. iOS's `KosyncProgress` mirrors it.
 */
object KosyncProgress {

    /**
     * The progress string KOReader reads back, or null for a position kosync cannot hold.
     *
     * A page counts from one. A reflowable position names the chapter's document fragment,
     * which KOReader opens at the start of that chapter. shortcut: exact to the chapter, not
     * to the paragraph; upgrade with an xpointer conversion when a reader asks.
     */
    fun progress(position: ReadingPosition, fragment: Int = 1): String? = when (position) {
        is ReadingPosition.Page -> (position.index + 1).toString()
        is ReadingPosition.Reflowable -> "/body/DocFragment[${maxOf(1, fragment)}]/body"
        is ReadingPosition.Listening -> null
    }

    /**
     * The server's place as a position of the same kind as [local].
     *
     * A page number is trusted when it fits the book. Anything else (an xpointer, a number
     * past the end) falls back to the percentage, which every KOReader format sends.
     */
    fun position(remote: KosyncRemote, like: ReadingPosition): ReadingPosition {
        val fraction = remote.percentage.coerceIn(0.0, 1.0)
        return when (like) {
            is ReadingPosition.Page -> {
                val page = remote.progress.toIntOrNull()
                if (page != null && page in 1..maxOf(1, like.total)) {
                    ReadingPosition.Page(page - 1, like.total)
                } else {
                    ReadingPosition.Page(Math.round(fraction * maxOf(0, like.total - 1)).toInt(), like.total)
                }
            }
            is ReadingPosition.Reflowable -> ReadingPosition.Reflowable(fraction, like.locator)
            is ReadingPosition.Listening -> like
        }
    }

    /**
     * ADR-0006's table, applied to what the server said. The remote record wears the local
     * identity, and is never finished: a server cannot unfinish a book, and kosync has no
     * finished flag to set.
     */
    fun merge(remote: KosyncRemote, into: ReadingProgress): ProgressMergeOutcome {
        val said = into.copy(
            position = position(remote, into.position),
            isFinished = false,
            finishedAtEpochMillis = null,
        )
        return ProgressMerge.merge(local = into, remote = said)
    }
}
