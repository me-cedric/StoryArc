package app.storyarc.core.model

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * `reading-progress`, *Reading statistics*. iOS's `ReadingStatisticsTests` asserts the same
 * table.
 */
class ReadingStatisticsTest {
    private val utc = ZoneId.of("UTC")

    /** 2026-06-15 12:00 UTC, a Monday. */
    private val now = 1_781_524_800_000L
    private val dayMillis = 86_400_000L

    private fun day(offset: Int) = now + offset * dayMillis

    private fun key(offset: Int) = ReadingStatistics.dayKey(day(offset), utc)

    private fun stats(days: Map<Int, Int> = emptyMap(), finished: List<Long> = emptyList()) =
        ReadingStatistics.of(days.mapKeys { key(it.key) }, finished, now, utc)

    @Test
    fun `a day is named year, month and day`() {
        assertEquals("2026-06-15", key(0))
    }

    @Test
    fun `nothing read gives zeroes`() {
        assertEquals(ReadingStatistics(0, 0, 0), stats())
    }

    @Test
    fun `time read is the sum of every day`() {
        assertEquals(1_860, stats(mapOf(0 to 600, -3 to 1_200, -400 to 60)).totalSeconds)
    }

    @Test
    fun `books finished counts this year only`() {
        assertEquals(2, stats(finished = listOf(day(-1), day(-30), day(-200))).finishedThisYear)
    }

    @Test
    fun `a streak counts the days in a row up to today`() {
        assertEquals(3, stats(mapOf(0 to 30, -1 to 30, -2 to 30, -4 to 30)).currentStreak)
    }

    @Test
    fun `a day not yet read does not break a streak that ran to yesterday`() {
        assertEquals(2, stats(mapOf(-1 to 30, -2 to 30)).currentStreak)
    }

    @Test
    fun `a missed day ends the streak`() {
        assertEquals(0, stats(mapOf(-2 to 30, -3 to 30)).currentStreak)
    }

    @Test
    fun `a day with no seconds is not a day read`() {
        assertEquals(1, stats(mapOf(0 to 0, -1 to 30)).currentStreak)
    }

    @Test
    fun `a gap between saves counts as reading, up to the cap`() {
        assertEquals(20, ReadingStatistics.credit(now - 20_000, now, now))
        assertEquals(180, ReadingStatistics.credit(now - 900_000, now, now))
    }

    @Test
    fun `no credit for a save that is not after the last, or not live`() {
        assertEquals(0, ReadingStatistics.credit(now, now, now))
        assertEquals(0, ReadingStatistics.credit(now + 5_000, now, now))
        val old = now - 3_600_000
        assertEquals(0, ReadingStatistics.credit(old - 20_000, old, now))
    }
}
