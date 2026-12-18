package app.storyarc.core.kosync

import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.OpdsTrust
import app.storyarc.core.catalogue.UntrustedCertificate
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
) {
    companion object {
        fun authorize(account: KosyncAccount) = request("users/auth", "GET", account)

        fun progress(document: String, account: KosyncAccount) =
            request("syncs/progress/$document", "GET", account)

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
        val connection = try {
            URL(request.url).openConnection() as HttpURLConnection
        } catch (_: java.io.IOException) {
            throw KosyncError.Unreachable()
        }
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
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
                in 200..299 -> connection.inputStream.use { it.readBytes().decodeToString() }
                else -> throw KosyncError.Unreachable()
            }
        } catch (_: java.io.IOException) {
            throw KosyncError.Unreachable()
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 15_000
    }
}
