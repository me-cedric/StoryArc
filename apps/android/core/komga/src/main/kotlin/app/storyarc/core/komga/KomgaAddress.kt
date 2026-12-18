package app.storyarc.core.komga

import app.storyarc.core.catalogue.OpdsCredential
import app.storyarc.core.catalogue.WebDavAddress
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceKind
import app.storyarc.core.model.reachesOnlyAnotherDevice
import app.storyarc.core.persistence.CredentialStore
import java.net.URI
import java.net.URLEncoder
import java.util.Base64

/**
 * Where a Komga server is and how to prove who you are.
 *
 * Komga takes an API key in `X-API-Key`, or Basic authentication. With a [username] the
 * [secret] is a password, without one it is an API key. iOS's `KomgaAddress` is the same type.
 */
data class KomgaAddress(
    /** The server's root, with no `/api` and no trailing slash. */
    val base: String,
    val secret: String,
    val username: String? = null,
) {
    /** The one header that carries the credential, for the client and for the download queue. */
    val credentialHeader: Pair<String, String>
        get() = if (username.isNullOrEmpty()) {
            "X-API-Key" to secret
        } else {
            "Authorization" to "Basic " + Base64.getEncoder().encodeToString("$username:$secret".toByteArray())
        }

    /** The credential as the secure store holds it: the catalogue's own format, so a download that resumes after a restart still carries it. */
    val credential: OpdsCredential
        get() = if (username.isNullOrEmpty()) {
            OpdsCredential.Header("X-API-Key", secret)
        } else {
            OpdsCredential.Basic(username, secret)
        }

    val stored: String get() = credential.stored

    /**
     * Whether the credential may not be sent: `http` to a host that is not on the local network.
     * The same rule, and the same list of local hosts, as a WebDAV folder.
     */
    val refusesClearTextCredentials: Boolean
        get() = WebDavAddress.parse(base, "user")?.refusesClearTextCredentials ?: true

    /** One of Komga's routes, relative to the base. The query values are encoded. */
    fun endpoint(path: String, query: List<Pair<String, String>> = emptyList()): String {
        val parameters = if (query.isEmpty()) {
            ""
        } else {
            "?" + query.joinToString("&") { (name, value) -> name + "=" + URLEncoder.encode(value, "UTF-8") }
        }
        return "$base/api/$path$parameters"
    }

    /** Where one book's file comes from. A path and an id, and no secret. */
    fun fileUrl(bookId: String): String = endpoint("v1/books/${segment(bookId)}/file")

    /** The server and whether a secret is held, never the secret. */
    override fun toString(): String =
        "KomgaAddress(base=$base, username=$username, secret=${if (secret.isEmpty()) "none" else "redacted"})"

    companion object {
        /**
         * The address a saved Komga source answers at, or null for another kind, a source that
         * reaches only another device, or one whose secret has gone (which asks the reader to sign in).
         */
        fun of(source: Source, credentials: CredentialStore?): KomgaAddress? {
            if (source.kind != SourceKind.KOMGA_SERVER || source.reachesOnlyAnotherDevice) return null
            val base = source.locator ?: return null
            val reference = source.credentialReference ?: return null
            return credentials?.secret(reference)?.let { fromStored(base, it) }
        }

        /** An address read back from [stored], or null when it holds no credential this kind knows. */
        fun fromStored(base: String, stored: String): KomgaAddress? = when (val held = OpdsCredential.of(stored)) {
            is OpdsCredential.Header -> if (held.name == "X-API-Key") from(base, held.value) else null
            is OpdsCredential.Basic -> from(base, held.password, held.user)
            else -> null
        }

        /**
         * An id as one path segment: whatever it holds, it cannot climb out of its route.
         * An id that is empty, `.` or `..` is refused with [KomgaError.BadAddress], because `.` is not encoded.
         */
        fun segment(id: String): String {
            if (id.isEmpty() || id == "." || id == "..") throw KomgaError.BadAddress
            return URLEncoder.encode(id, "UTF-8").replace("+", "%20")
        }

        /**
         * An address from what a reader typed. A missing scheme is completed to `https`.
         * Null for no host, a scheme other than `http` or `https`, or an empty secret.
         */
        fun from(base: String, secret: String, username: String? = null): KomgaAddress? {
            val key = secret.trim()
            val typed = base.trim()
            if (key.isEmpty() || typed.isEmpty() || typed.any { it.isWhitespace() }) return null
            // The secret travels in a header: a control character would split the request.
            if (listOfNotNull(key, typed, username).any { text -> text.any { it.isISOControl() } }) return null
            val uri = runCatching { URI(if (typed.contains("://")) typed else "https://$typed") }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            if (uri.rawQuery != null || uri.rawFragment != null) return null
            var path = uri.rawPath.orEmpty().trimEnd('/')
            if (path.endsWith("/api")) path = path.dropLast(4)
            val port = if (uri.port > 0) ":${uri.port}" else ""
            val shown = if (host.contains(':')) "[$host]" else host
            return KomgaAddress("$scheme://$shown$port$path", key, username?.trim()?.takeIf { it.isNotEmpty() })
        }
    }
}
