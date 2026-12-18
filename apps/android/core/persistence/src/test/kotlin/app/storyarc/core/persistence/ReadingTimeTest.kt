package app.storyarc.core.persistence

import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * `reading-progress`, *Reading statistics*: the time between live saves is credited to the
 * day, and clearing history clears it. iOS's `ReadingTimeTests` asserts the same cases.
 */
@RunWith(RobolectricTestRunner::class)
// Robolectric ships no image for API 37, and nothing here has an API level in it.
@Config(sdk = [34])
class ReadingTimeTest {
    private val identity = PublicationIdentity(normalizedPath = "/comics/bone.cbz")
    private val time = ReadingTimeStore(FakePreferences())
    private val store = ProgressStore.inMemory(RuntimeEnvironment.getApplication(), time)

    private fun page(index: Int, at: Long) = ReadingProgress(
        identity = identity,
        position = ReadingPosition.Page(index, 20),
        updatedAtEpochMillis = at,
    )

    private fun total() = time.secondsByDay().values.sum()

    @Test
    fun `the gap between two live saves is credited`() = runBlocking {
        val now = System.currentTimeMillis()
        store.save(page(1, now - 30_000))
        store.save(page(2, now))
        assertEquals(30, total())
    }

    @Test
    fun `the first save of a publication credits nothing`() = runBlocking {
        store.save(page(1, System.currentTimeMillis()))
        assertEquals(0, total())
    }

    @Test
    fun `a save stamped in the past, as an import writes, credits nothing`() = runBlocking {
        val old = System.currentTimeMillis() - 86_400_000
        store.save(page(1, old - 30_000))
        store.save(page(2, old))
        assertEquals(0, total())
    }

    @Test
    fun `clearing history clears the time read`() = runBlocking {
        val now = System.currentTimeMillis()
        store.save(page(1, now - 30_000))
        store.save(page(2, now))
        store.clear()
        assertTrue(time.secondsByDay().isEmpty())
    }

    @Test
    fun `seconds add up within one day, and zero adds nothing`() {
        val utc = ZoneId.of("UTC")
        val moment = 1_781_524_800_000L
        time.add(20, moment, utc)
        time.add(40, moment, utc)
        time.add(0, moment, utc)
        assertEquals(mapOf("2026-06-15" to 60), time.secondsByDay())
    }
}
