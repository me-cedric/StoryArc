package app.storyarc.core.persistence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The same cases as iOS's `KomgaProgressStoreTests`. */
class KomgaProgressStoreTest {
    private fun store() = KomgaProgressStore(FakePreferences())
    private val origin = KomgaOrigin("s1", "b1", pages = 20)

    @Test
    fun anOriginIsRememberedPerPublicationAndFoundByBook() {
        val store = store()
        store.remember("p1", origin)
        assertEquals(origin, store.origin("p1"))
        assertEquals("p1", store.publicationForBook("b1", "s1"))
        assertNull(store.publicationForBook("b1", "other"))
        assertEquals(setOf("p1"), store.rememberedPublications())
    }

    @Test
    fun oneWriteIsHeldPerBookAndTheLatestWins() {
        val store = store()
        store.hold(KomgaUnsent(origin, page = 3))
        store.hold(KomgaUnsent(origin, page = 9))
        assertEquals(listOf(9), store.unsent().map { it.page })
    }

    @Test
    fun sentDropsWhatWasDeliveredAndKeepsALaterWriteForTheSameBook() {
        val store = store()
        val first = KomgaUnsent(origin, page = 3)
        store.hold(first)
        store.hold(KomgaUnsent(origin, page = 4))
        store.sent(listOf(first))
        assertEquals(listOf(4), store.unsent().map { it.page })
        store.drop(first.key)
        assertEquals(emptyList<KomgaUnsent>(), store.unsent())
    }

    @Test
    fun forgettingASourceRemovesItsOriginsAndItsHeldWrites() {
        val store = store()
        store.remember("p1", origin)
        store.remember("p2", KomgaOrigin("s2", "b2"))
        store.hold(KomgaUnsent(origin, page = 3))
        store.forget("s1")
        assertNull(store.origin("p1"))
        assertEquals(setOf("p2"), store.rememberedPublications())
        assertEquals(emptyList<KomgaUnsent>(), store.unsent())
    }
}
