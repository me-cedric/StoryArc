package app.storyarc.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.min

/**
 * What the reading statistics section states: time read, books finished this year, and the
 * current streak. Worked out on the device from two things it holds: the seconds read on each
 * day, and the moments publications were finished.
 *
 * A day is a local calendar day, named by [dayKey]. iOS's `ReadingStatistics` mirrors this
 * type case for case.
 */
data class ReadingStatistics(
    val totalSeconds: Int,
    val finishedThisYear: Int,
    val currentStreak: Int,
) {
    companion object {
        /**
         * The longest gap between two saved positions that counts as reading. A longer gap is
         * a break, not a page that took that long.
         */
        const val CREDIT_CAP_SECONDS = 180L

        /**
         * How close to now a saved position must be to count as live reading. An import or a
         * sync writes positions stamped in the past, and they are not reading.
         */
        const val LIVE_WINDOW_SECONDS = 60L

        fun of(
            secondsByDay: Map<String, Int>,
            finishedAtEpochMillis: List<Long>,
            nowEpochMillis: Long,
            zone: ZoneId,
        ): ReadingStatistics {
            val today = dayOf(nowEpochMillis, zone)
            fun read(day: LocalDate) = (secondsByDay[day.toString()] ?: 0) > 0

            // A day with no reading yet today does not break a streak that ran up to yesterday.
            var day = if (read(today)) today else today.minusDays(1)
            var streak = 0
            while (read(day)) {
                streak++
                day = day.minusDays(1)
            }
            return ReadingStatistics(
                totalSeconds = secondsByDay.values.sum(),
                finishedThisYear = finishedAtEpochMillis.count { dayOf(it, zone).year == today.year },
                currentStreak = streak,
            )
        }

        /** The key a day is stored under: `yyyy-MM-dd` in the zone given. */
        fun dayKey(epochMillis: Long, zone: ZoneId): String = dayOf(epochMillis, zone).toString()

        /**
         * The seconds of reading a saved position stands for: the gap since the one before it,
         * capped. Zero when the save is not live, or does not come after the previous one.
         */
        fun credit(previousMillis: Long, savedMillis: Long, nowMillis: Long): Int {
            if (abs(nowMillis - savedMillis) > LIVE_WINDOW_SECONDS * 1000) return 0
            val gap = (savedMillis - previousMillis) / 1000
            return if (gap > 0) min(gap, CREDIT_CAP_SECONDS).toInt() else 0
        }

        private fun dayOf(epochMillis: Long, zone: ZoneId): LocalDate =
            Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
    }
}
