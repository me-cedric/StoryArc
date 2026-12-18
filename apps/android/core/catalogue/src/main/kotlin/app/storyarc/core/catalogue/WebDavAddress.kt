package app.storyarc.core.catalogue

import java.net.URI

/**
 * A WebDAV folder as a reader typed it: an address, and maybe a user name and password.
 *
 * `network-share`'s *WebDAV transport*. The address is the folder the library is rooted at.
 * The user name travels in [locator] as for an SMB share; the password never does, because
 * the registry holds one string per source and `sources` forbids a secret in it. iOS's
 * `WebDavAddress` is the same type.
 */
data class WebDavAddress(
    /** Scheme, authority and path, with no user info and no trailing slash. */
    val url: String,
    val username: String? = null,
    val password: String? = null,
) {
    private val uri: URI = URI(url)

    val origin: OpdsOrigin get() = checkNotNull(OpdsOrigin.of(url))

    val isGuest: Boolean get() = username.isNullOrEmpty()

    /** The path of the folder, percent-decoded, and `/` for the root. */
    val rootPath: String get() = uri.path.orEmpty().trimEnd('/').ifEmpty { "/" }

    val displayName: String get() = uri.host + rootPath.trimEnd('/')

    val credential: OpdsCredential.Basic?
        get() = if (isGuest) null else OpdsCredential.Basic(username.orEmpty(), password.orEmpty())

    /**
     * Whether the credentials may not be sent.
     *
     * Basic puts the password on the wire in clear text on every request, so it goes over
     * `https`, or over `http` to a host on the local network. That is the set iOS App
     * Transport Security already allows for `http`. Android permits all clear text, so the
     * rule is applied here on both platforms. A guest address is never refused.
     */
    val refusesClearTextCredentials: Boolean
        get() = !isGuest && uri.scheme == "http" && !isLocalHost(uri.host)

    /** The address of a file or folder at a server [path], the way the server will be asked. */
    fun url(path: String): String {
        val encoded = URI(null, null, if (path.startsWith("/")) path else "/$path", null).rawPath
        return "${origin.scheme}://${authority()}$encoded"
    }

    /** `host` or `host:port`, as a `Host` header and an address write it. */
    fun authority(): String {
        val port = origin.port
        val standard = if (origin.scheme == "https") 443 else 80
        val host = if (origin.host.contains(':')) "[${origin.host}]" else origin.host
        return if (port == standard) host else "$host:$port"
    }

    /** What the source registry stores: the address with the user name and without the password. */
    val locator: String
        get() {
            val user = username?.takeIf { it.isNotEmpty() }
                ?.let { URI(null, it, "h", -1, null, null, null).rawUserInfo + "@" }
                .orEmpty()
            return "${origin.scheme}://$user${authority()}${uri.rawPath.orEmpty().trimEnd('/')}"
        }

    companion object {
        /** The most a password-less address of this app names: a scheme, so the sheet can tell `smb://` apart. */
        fun isWebDavLocator(locator: String): Boolean =
            locator.startsWith("http://", ignoreCase = true) || locator.startsWith("https://", ignoreCase = true)

        /**
         * Reads what a reader typed. A missing scheme is completed to `https`, never `http`,
         * so reaching a server in clear text takes a reader typing `http://`. Null for an
         * address with no host, another scheme, or a query or fragment, which a folder does
         * not have.
         */
        fun parse(typed: String, username: String? = null, password: String? = null): WebDavAddress? {
            val trimmed = typed.trim()
            if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
            val full = if ("://" in trimmed) trimmed else "https://$trimmed"
            val uri = runCatching { URI(full) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            if (scheme != "http" && scheme != "https") return null
            if (uri.rawQuery != null || uri.rawFragment != null) return null
            val port = if (uri.port == -1) "" else ":${uri.port}"
            val shown = if (host.contains(':')) "[$host]" else host
            val path = uri.rawPath.orEmpty().trimEnd('/')
            // A user name written into the address is the same as one typed in the field.
            val user = username?.takeIf { it.isNotEmpty() } ?: uri.userInfo?.substringBefore(':')?.takeIf { it.isNotEmpty() }
            return WebDavAddress("$scheme://$shown$port$path", user, password)
        }

        /** Reads a stored [locator] back, with the password from the secure store. */
        fun fromLocator(locator: String, password: String?): WebDavAddress? =
            if (isWebDavLocator(locator)) parse(locator, password = password) else null

        /** `localhost`, `.local` names, names with no dot, and private or link-local IP literals. */
        internal fun isLocalHost(host: String?): Boolean {
            val name = host?.lowercase()?.trim('[', ']') ?: return false
            if (name == "localhost" || name.endsWith(".local") || name == "::1") return true
            if (name.startsWith("fe80:") || name.startsWith("fc") && name.contains(':') || name.startsWith("fd") && name.contains(':')) return true
            val octets = name.split('.').mapNotNull { it.toIntOrNull() }
            if (name.split('.').size == 4 && octets.size == 4 && octets.all { it in 0..255 }) {
                val (a, b) = octets
                return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254)
            }
            return !name.contains('.') && !name.contains(':')
        }
    }
}
