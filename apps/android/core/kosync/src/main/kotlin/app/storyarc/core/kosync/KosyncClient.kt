package app.storyarc.core.kosync

import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.OpdsTrust
import app.storyarc.core.catalogue.UntrustedCertificate
import app.storyarc.core.catalogue.WebDavAddress
import app.storyarc.core.model.KosyncAccount
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** One request of the kosync API, as data, so a test can read it. */
data class KosyncRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val body: String? = null,
    val timeoutMillis: Int = 15_000,
) {
    companion object {
        fun authorize(account: KosyncAccount) = request("users/auth", "GET", account)

        fun progress(document: String, account: KosyncAccount) =
            request("syncs/progress/$document", "GET", account).copy(timeoutMillis = PULL_TIMEOUT_MILLIS)

        fun push(document: String, progress: String, percentage: Double, account: KosyncAccount, device: String): KosyncRequest {
            val body = buildJsonObject {
                put("document", JsonPrimitive(document))
                put("progress", JsonPrimitive(progress))
                put("percentage", JsonPrimitive(percentage))
                put("device", JsonPrimitive(device))
                put("device_id", JsonPrimitive(account.deviceId))
            }
            val base = request("syncs/progress", "PUT", account)
            return base.copy(headers = base.headers + ("Content-Type" to "application/json"), body = body.toString())
        }

        /** A pull holds the opening of a book, so a server that stalls is given four seconds. */
        const val PULL_TIMEOUT_MILLIS = 4_000

        private fun request(path: String, method: String, account: KosyncAccount) = KosyncRequest(
            method = method,
            url = "${account.address.trimEnd('/')}/$path",
            headers = mapOf(
                "Accept" to "application/vnd.koreader.v1+json",
                "x-auth-user" to account.user,
                "x-auth-key" to account.key,
            ),
        )
    }
}

sealed class KosyncError(message: String) : Exception(message) {
    /** The server did not answer, or answered something that is not kosync. */
    class Unreachable : KosyncError("unreachable")

    /** The server refused the user or the key (401). */
    class Refused : KosyncError("refused")

    /** The server's certificate is not one the system trusts and the reader has not pinned. */
    class Untrusted(val certificate: UntrustedCertificate) : KosyncError("untrusted certificate")
}

/** Which addresses a kosync account may name: `http` or `https`, and the key never in clear text to a public host. */
object KosyncAddress {
    fun accepts(address: String): Boolean {
        val scheme = address.substringBefore("://", "").lowercase()
        // A user name makes the address one that carries credentials, which is what the rule asks about.
        return (scheme == "http" || scheme == "https") &&
            WebDavAddress.parse(address, "user")?.refusesClearTextCredentials == false
    }
}

/** Talks to the server the reader configured, and to no other. */
class KosyncClient(private val account: KosyncAccount, private val pins: CertificatePins = CertificatePins()) {

    /** Throws [KosyncError] unless the server accepts this user and key. */
    suspend fun authorize() {
        send(KosyncRequest.authorize(account))
    }

    /** The server's record for a book, or null when it has none. */
    suspend fun progress(document: String): KosyncRemote? =
        KosyncRemote.parse(send(KosyncRequest.progress(document, account)))

    suspend fun push(document: String, progress: String, percentage: Double, device: String = "StoryArc") {
        send(KosyncRequest.push(document, progress, percentage, account, device))
    }

    private suspend fun send(request: KosyncRequest): String = withContext(Dispatchers.IO) {
        // Any other scheme would not even be an HttpURLConnection.
        if (!KosyncAddress.accepts(account.address)) throw KosyncError.Unreachable()
        val connection = try {
            URL(request.url).openConnection() as HttpURLConnection
        } catch (_: java.io.IOException) {
            throw KosyncError.Unreachable()
        }
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = request.timeoutMillis
            connection.readTimeout = request.timeoutMillis
            // A redirect would carry the key headers to another origin: it counts as unreachable.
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
                // The certificate is the story, and the handshake exception is not.
                untrusted?.get()?.let { throw KosyncError.Untrusted(it) }
                throw error
            }
            when (status) {
                401 -> throw KosyncError.Refused()
                // A book the server has never seen can answer 404 on some servers; that is no record.
                404 -> "{}"
                in 200..299 -> connection.inputStream.use { capped(it) }
                else -> throw KosyncError.Unreachable()
            }
        } catch (_: java.io.IOException) {
            throw KosyncError.Unreachable()
        } finally {
            connection.disconnect()
        }
    }

    /** The body, or [KosyncError.Unreachable] at the first byte over the cap. */
    private fun capped(stream: java.io.InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) return out.toByteArray().decodeToString()
            out.write(buffer, 0, read)
            if (out.size() > MAX_BODY_BYTES) throw KosyncError.Unreachable()
        }
    }

    private companion object {
        const val MAX_BODY_BYTES = 1024 * 1024
    }
}
