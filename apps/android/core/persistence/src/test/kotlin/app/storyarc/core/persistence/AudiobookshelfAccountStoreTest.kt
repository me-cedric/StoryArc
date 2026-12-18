package app.storyarc.core.persistence

import app.storyarc.core.model.AudiobookshelfAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The account a reader added: address and user plain, the token in the secure store. */
class AudiobookshelfAccountStoreTest {

    private class MapSecrets : SourceSecretStore {
        val map = mutableMapOf<String, String>()
        override fun save(secret: String, reference: String) = true.also { map[reference] = secret }
        override fun secret(reference: String) = map[reference]
        override fun remove(reference: String) = true.also { map.remove(reference) }
    }

    private val preferences = FakePreferences()
    private val store = AudiobookshelfAccountStore(preferences, MapSecrets())

    @Test
    fun `no account is stored at first`() {
        assertNull(store.load())
    }

    @Test
    fun `a saved account reads back, and the token is not in the preferences`() {
        val account = AudiobookshelfAccount("https://abs.example", "ann", "tok-secret")
        assertTrue(store.save(account))
        assertEquals(account, store.load())
        assertFalse(preferences.all.values.any { it.toString().contains("tok-secret") })
        store.clear()
        assertNull(store.load())
    }
}
