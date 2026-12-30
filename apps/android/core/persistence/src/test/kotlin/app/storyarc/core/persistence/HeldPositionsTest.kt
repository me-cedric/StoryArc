package app.storyarc.core.persistence

import org.junit.Assert.assertEquals
import org.junit.Test

/** The count the activity indicator shows: plain positions only, never a mark or a list edit. */
class HeldPositionsTest {
    private val origin = KavitaOrigin("00000000-0000-0000-0000-000000000001", 1, 2, 3, 4)

    @Test
    fun `only plain positions are counted`() {
        val store = KavitaProgressStore(FakePreferences())
        assertEquals(0, store.heldPositions())
        store.hold(KavitaUnsent(origin, page = 5))
        store.hold(KavitaUnsent(origin.copy(chapterId = 9), page = 1))
        store.hold(KavitaUnsent(origin.copy(chapterId = 10), page = 1, mark = true))
        store.hold(KavitaUnsent(origin.copy(chapterId = 11), page = 0, listId = 7))
        assertEquals(2, store.heldPositions())
    }

    @Test
    fun `a position sent leaves the count`() {
        val store = KavitaProgressStore(FakePreferences())
        val held = KavitaUnsent(origin, page = 5)
        store.hold(held)
        store.sent(listOf(held))
        assertEquals(0, store.heldPositions())
    }
}
