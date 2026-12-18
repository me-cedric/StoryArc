package app.storyarc.core.model

import java.security.MessageDigest

/**
 * A configured KOReader sync server. The key is KOReader's: the MD5 of the password, in hex.
 *
 * iOS's `KosyncAccount` is the same value.
 */
data class KosyncAccount(
    val address: String,
    val user: String,
    val key: String,
    /** Names this install to the server, so KOReader can show which device wrote a position. */
    val deviceId: String,
) {
    companion object {
        fun key(password: String): String =
            MessageDigest.getInstance("MD5").digest(password.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
