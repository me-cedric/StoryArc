package app.storyarc.core.persistence

import app.storyarc.core.model.KosyncAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The account a reader typed: address and user plain, the key in the secure store. */
class KosyncAccountStoreTest {

    private class MapSecrets : SourceSecretStore {
        val map = mutableMapOf<String, String>()
        override fun save(secret: String, reference: String) = true.also { map[reference] = secret }
        override fun secret(reference: String) = map[reference]
        override fun remove(reference: String) = true.also { map.remove(reference) }
    }

    private val preferences = FakePreferences()
    private val secrets = MapSecrets()
    private val store = KosyncAccountStore(preferences, secrets)

    @Test
    fun `no account is stored at first`() {
        assertNull(store.load())
    }

    @Test
    fun `a saved account reads back, and the key is not in the preferences`() {
        val account = KosyncAccount("https://k.example", "ann", "abc123", "d")
        assertTrue(store.save(account))
        assertEquals(account, store.load())
        assertFalse(preferences.all.values.any { it.toString().contains("abc123") })
        store.clear()
        assertNull(store.load())
    }
}
