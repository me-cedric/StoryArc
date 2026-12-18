package app.storyarc.core.audiobookshelf

import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.OpdsTrust
import app.storyarc.core.catalogue.UntrustedCertificate
import app.storyarc.core.catalogue.WebDavAddress
import app.storyarc.core.model.AudiobookshelfAccount
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** One request of the Audiobookshelf API, as data, so a test can read it. */
data class AbsRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val body: String? = null,
    val limit: Int = JSON_LIMIT,
) {
    /** The route only: the headers hold the token and the login body holds the password. */
    override fun toString(): String = "AbsRequest($method $url)"

    companion object {
        const val JSON_LIMIT = 4 * 1024 * 1024
        const val COVER_LIMIT = 8 * 1024 * 1024

        fun login(address: String, user: String, password: String): AbsRequest {
            val body = buildJsonObject {
                put("username", JsonPrimitive(user))
                put("password", JsonPrimitive(password))
            }
            return AbsRequest(
                "POST", "${address.trimEnd('/')}/login",
                mapOf("Accept" to "application/json", "Content-Type" to "application/json"), body.toString(),
            )
        }

        fun libraries(a: AudiobookshelfAccount) = authed("GET", "api/libraries", a)

        fun items(a: AudiobookshelfAccount, library: String, page: Int, size: Int) = authed(
            "GET", "api/libraries/${enc(library)}/items?limit=$size&page=$page&sort=media.metadata.title", a,
        )

        fun item(a: AudiobookshelfAccount, id: String) = authed("GET", "api/items/${enc(id)}?expanded=1", a)

        fun cover(a: AudiobookshelfAccount, id: String) =
            authed("GET", "api/items/${enc(id)}/cover?width=400", a).copy(limit = COVER_LIMIT)

        /** The request for one audio file. The download path sends it; the token stays in the header. */
        fun file(a: AudiobookshelfAccount, id: String, ino: String) =
            authed("GET", "api/items/${enc(id)}/file/${enc(ino)}/download", a)

        fun progress(a: AudiobookshelfAccount, id: String) = authed("GET", "api/me/progress/${enc(id)}", a)

        /**
         * Sends one local position. `PATCH /api/me/progress` would be the plain route, but
         * `HttpURLConnection` refuses PATCH, so this uses the POST route that takes a list. The
         * server keeps the record with the newer `lastUpdate`, so [nowMillis] is sent.
         * shortcut: that route is marked deprecated in the API docs; upgrade to PATCH when it goes.
         */
        fun push(
            a: AudiobookshelfAccount, id: String, currentTime: Double, duration: Double, finished: Boolean,
            nowMillis: Long = System.currentTimeMillis(),
        ): AbsRequest {
            val entry = buildJsonObject {
                put("id", JsonPrimitive("local_$id"))
                put("libraryItemId", JsonPrimitive(id))
                put("currentTime", JsonPrimitive(currentTime))
                put("duration", JsonPrimitive(duration))
                put("progress", JsonPrimitive(if (duration > 0) (currentTime / duration).coerceIn(0.0, 1.0) else 0.0))
                put("isFinished", JsonPrimitive(finished))
                put("lastUpdate", JsonPrimitive(nowMillis))
            }
            val body = buildJsonObject { put("localMediaProgress", JsonArray(listOf(entry))) }
            val base = authed("POST", "api/me/sync-local-progress", a)
            return base.copy(headers = base.headers + ("Content-Type" to "application/json"), body = body.toString())
        }

        /** `.` is not encoded, so an id of `.` or `..` would become a path segment of its own. */
        private fun enc(part: String): String {
            if (part.isEmpty() || part == "." || part == "..") throw AbsError.BadId()
            return URLEncoder.encode(part, "UTF-8").replace("+", "%20")
        }

        private fun authed(method: String, path: String, a: AudiobookshelfAccount) = AbsRequest(
            method, "${a.address.trimEnd('/')}/$path",
            mapOf("Accept" to "application/json", "Authorization" to "Bearer ${a.token}"),
        )
    }
}

sealed class AbsError(message: String) : Exception(message) {
    /** The server did not answer, or answered something that is not Audiobookshelf. */
    class Unreachable : AbsError("unreachable")

    /** The server refused the user, the password or the token (401, 403). */
    class Refused : AbsError("refused")

    /** The server has no such item or record (404). */
    class NotFound : AbsError("not found")

    /** An id that is empty, `.` or `..` is never sent. */
    class BadId : AbsError("bad id")

    /** The server's certificate is not one the system trusts and the reader has not pinned. */
    class Untrusted(val certificate: UntrustedCertificate) : AbsError("untrusted certificate")
}

/** Which addresses a server may be at: `http` or `https`, and a credential never in clear text to a public host. */
object AbsAddress {
    fun accepts(address: String): Boolean {
        val scheme = address.substringBefore("://", "").lowercase()
        return (scheme == "http" || scheme == "https") &&
            WebDavAddress.parse(address, "user")?.refusesClearTextCredentials == false
    }
}

/** Talks to the server the reader typed, and to no other. */
class AudiobookshelfClient(private val pins: CertificatePins = CertificatePins()) {

    /** The token for a user and password, or [AbsError.Refused]. The password is not kept. */
    suspend fun login(address: String, user: String, password: String): AudiobookshelfAccount {
        val token = decode<AbsLogin>(send(AbsRequest.login(address, user, password), address)).user.token
        if (token.isEmpty() || token.any { it.isISOControl() }) throw AbsError.Refused()
        return AudiobookshelfAccount(address.trimEnd('/'), user, token)
    }

    suspend fun libraries(a: AudiobookshelfAccount): List<AbsLibrary> =
        decode<AbsLibraries>(send(AbsRequest.libraries(a), a.address)).libraries.filter { it.isBooks }

    suspend fun items(a: AudiobookshelfAccount, library: String, page: Int = 0, size: Int = 50): AbsPage =
        decode(send(AbsRequest.items(a, library, page, size), a.address))

    suspend fun item(a: AudiobookshelfAccount, id: String): AbsItem =
        decode(send(AbsRequest.item(a, id), a.address))

    suspend fun cover(a: AudiobookshelfAccount, id: String): ByteArray = send(AbsRequest.cover(a, id), a.address)

    /** The server's record for a book, or null when it has none. */
    suspend fun progress(a: AudiobookshelfAccount, id: String): AbsProgress? = try {
        decode<AbsProgress>(send(AbsRequest.progress(a, id), a.address))
    } catch (_: AbsError.NotFound) {
        null
    }

    suspend fun push(a: AudiobookshelfAccount, id: String, currentTime: Double, duration: Double, finished: Boolean) {
        send(AbsRequest.push(a, id, currentTime, duration, finished), a.address)
    }

    private inline fun <reified T> decode(body: ByteArray): T =
        runCatching { absJson.decodeFromString<T>(body.decodeToString()) }.getOrElse { throw AbsError.Unreachable() }

    private suspend fun send(request: AbsRequest, address: String): ByteArray = withContext(Dispatchers.IO) {
        // Any other scheme would not even be an HttpURLConnection.
        if (!AbsAddress.accepts(address)) throw AbsError.Unreachable()
        // `setRequestProperty` throws on a line break, and the token comes from the server or the reader.
        if (request.headers.values.any { value -> value.any { it.isISOControl() } }) throw AbsError.Refused()
        val connection = try {
            URL(request.url).openConnection() as HttpURLConnection
        } catch (_: IOException) {
            throw AbsError.Unreachable()
        }
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            connection.useCaches = false
            // A redirect would carry the token to another origin: it counts as unreachable.
            connection.instanceFollowRedirects = false
            request.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            // Installed before anything connects: writing a body opens the socket.
            val untrusted = (connection as? HttpsURLConnection)?.let { OpdsTrust.install(it, pins) }
            val status = try {
                request.body?.let {
                    connection.doOutput = true
                    connection.outputStream.use { out -> out.write(it.toByteArray()) }
                }
                connection.responseCode
            } catch (error: SSLHandshakeException) {
                untrusted?.get()?.let { throw AbsError.Untrusted(it) }
                throw error
            }
            when (status) {
                401, 403 -> throw AbsError.Refused()
                404 -> throw AbsError.NotFound()
                in 200..299 -> connection.inputStream.use { capped(it, request.limit) }
                else -> throw AbsError.Unreachable()
            }
        } catch (_: IOException) {
            throw AbsError.Unreachable()
        } finally {
            connection.disconnect()
        }
    }

    /** The body, or [AbsError.Unreachable] at the first byte over [limit]. */
    private fun capped(stream: InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) return out.toByteArray()
            out.write(buffer, 0, read)
            if (out.size() > limit) throw AbsError.Unreachable()
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 15_000
    }
}
