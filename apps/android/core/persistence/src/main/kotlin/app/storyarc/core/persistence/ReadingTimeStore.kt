package app.storyarc.core.persistence

import android.content.Context
import android.content.SharedPreferences
import app.storyarc.core.model.ReadingStatistics
import java.time.ZoneId
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * The seconds read on each day, kept only on this device.
 *
 * Not part of `ReadingProgress` and not in a library export: it is a record of when the
 * reader read, which no source and no other device needs. Clearing reading history clears it.
 *
 * iOS's `ReadingTimeStore` mirrors it.
 */
class ReadingTimeStore internal constructor(private val preferences: SharedPreferences) {
    companion object {
        private const val NAME = "app.storyarc.reading"
        private const val DAYS = "secondsByDay"

        fun open(context: Context): ReadingTimeStore =
            ReadingTimeStore(context.getSharedPreferences(NAME, Context.MODE_PRIVATE))

        private val json = Json { ignoreUnknownKeys = true }
    }

    /** Seconds read, keyed by [ReadingStatistics.dayKey]. */
    fun secondsByDay(): Map<String, Int> =
        preferences.getString(DAYS, null)
            ?.let { runCatching { json.decodeFromString<Map<String, Int>>(it) }.getOrNull() }
            ?: emptyMap()

    /** Adds seconds to the day of [atEpochMillis]. Zero or less changes nothing. */
    fun add(seconds: Int, atEpochMillis: Long, zone: ZoneId = ZoneId.systemDefault()) {
        if (seconds <= 0) return
        val key = ReadingStatistics.dayKey(atEpochMillis, zone)
        val days = secondsByDay()
        preferences.edit().putString(DAYS, json.encodeToString(days + (key to (days[key] ?: 0) + seconds))).apply()
    }

    fun clear() {
        preferences.edit().remove(DAYS).apply()
    }
}
