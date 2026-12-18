package app.storyarc.core.persistence

import android.content.SharedPreferences
import app.storyarc.core.model.AudiobookshelfAccount

/**
 * Where the Audiobookshelf account lives: address and user in preferences, the token in the
 * secure store, never in the preferences. iOS's `AudiobookshelfAccountStore` is the same split.
 */
class AudiobookshelfAccountStore(
    private val preferences: SharedPreferences,
    private val secrets: SourceSecretStore,
) {
    fun load(): AudiobookshelfAccount? {
        val address = preferences.getString("abs.address", null) ?: return null
        val user = preferences.getString("abs.user", null)?.takeIf { it.isNotEmpty() } ?: return null
        val token = secrets.secret(REFERENCE) ?: return null
        return AudiobookshelfAccount(address, user, token)
    }

    fun save(account: AudiobookshelfAccount): Boolean {
        if (!secrets.save(account.token, REFERENCE)) return false
        preferences.edit().putString("abs.address", account.address).putString("abs.user", account.user).apply()
        return true
    }

    fun clear() {
        secrets.remove(REFERENCE)
        preferences.edit().remove("abs.address").remove("abs.user").apply()
    }

    private companion object {
        const val REFERENCE = "abs.token"
    }
}
