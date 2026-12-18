package app.storyarc.core.persistence

import android.content.SharedPreferences
import app.storyarc.core.model.KosyncAccount

/**
 * Where the KOReader sync account lives: address, user and device in preferences, the key in
 * the secure store, never in the preferences. iOS's `KosyncAccountStore` is the same split.
 */
class KosyncAccountStore(
    private val preferences: SharedPreferences,
    private val secrets: SourceSecretStore,
) {
    fun load(): KosyncAccount? {
        val address = preferences.getString("kosync.address", null) ?: return null
        val user = preferences.getString("kosync.user", null)?.takeIf { it.isNotEmpty() } ?: return null
        val key = secrets.secret(REFERENCE) ?: return null
        return KosyncAccount(address, user, key, preferences.getString("kosync.device", null) ?: "")
    }

    fun save(account: KosyncAccount): Boolean {
        if (!secrets.save(account.key, REFERENCE)) return false
        preferences.edit()
            .putString("kosync.address", account.address)
            .putString("kosync.user", account.user)
            .putString("kosync.device", account.deviceId)
            .apply()
        return true
    }

    fun clear() {
        secrets.remove(REFERENCE)
        preferences.edit().remove("kosync.address").remove("kosync.user").remove("kosync.device").apply()
    }

    private companion object {
        const val REFERENCE = "kosync.key"
    }
}
