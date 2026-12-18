package app.storyarc.core.catalogue

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What [RawHttp] answers with when it cannot give an answer. */
sealed class RawHttpError(message: String) : IOException(message) {
    /** Nothing answered, or the answer broke off. A normal state, drawn grey. */
    data object Unreachable : RawHttpError("host unreachable")

    /** The address is not an `http` or `https` address. */
    data object BadUrl : RawHttpError("not a web address")

    /** The answer is larger or odder than the client accepts. */
    data object Hostile : RawHttpError("answer refused")

    /** The certificate is not trusted. Carries it so the reader can be asked to pin it. */
    data class Untrusted(val certificate: UntrustedCertificate) : RawHttpError("untrusted certificate")
}

/** One answer: the status, the headers with lower-case names, and the bounded body. */
class RawAnswer(val status: Int, val headers: Map<String, String>, val body: ByteArray)

/**
 * One HTTP request on a socket, for the verbs `HttpURLConnection` refuses (`PATCH`, `PROPFIND`).
 *
 * The same rules as the other clients: the certificate pin decides the TLS handshake before a
 * byte of the request is written, a redirect is returned as an answer and never followed (so a
 * credential header cannot reach another origin), the answer is bounded, and every wait has a
 * timeout. No keep-alive. iOS needs no such class, because `URLSession` sends any verb.
 *
 * shortcut: `WebDavClient` has its own copy of this reading code. Make it use this class when
 * that file is next touched.
 */
class RawHttp(
    private val pins: CertificatePins = CertificatePins(),
    private val timeoutMillis: Int = 20_000,
    private val maxBodyBytes: Long = MAX_RESPONSE_BYTES.toLong(),
) {
    private val refused = AtomicReference<UntrustedCertificate?>(null)

    suspend fun send(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
    ): RawAnswer = withContext(Dispatchers.IO) {
        val origin = OpdsOrigin.of(url) ?: throw RawHttpError.BadUrl
        // A control character in the method or a header would split the request.
        if (listOf(method).plus(headers.flatMap { listOf(it.key, it.value) }).any { text -> text.any { it.isISOControl() } }) {
            throw RawHttpError.BadUrl
        }
        val uri = runCatching { URI(url) }.getOrNull() ?: throw RawHttpError.BadUrl
        val target = (uri.rawPath?.ifEmpty { null } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
        val socket = open(origin)
        try {
            val head = buildString {
                append("$method $target HTTP/1.1\r\nHost: ${authority(origin)}\r\n")
                append("Connection: close\r\nUser-Agent: StoryArc\r\n")
                headers.forEach { (name, value) ->
                    append("$name: $value\r\n")
                }
                if (body != null) append("Content-Length: ${body.size}\r\n")
                append("\r\n")
            }
            socket.getOutputStream().apply {
                write(head.toByteArray(Charsets.ISO_8859_1))
                body?.let { write(it) }
                flush()
            }
            read(socket.getInputStream().buffered())
        } catch (error: SSLHandshakeException) {
            refused.getAndSet(null)?.let { throw RawHttpError.Untrusted(it) }
            throw RawHttpError.Unreachable
        } catch (error: RawHttpError) {
            throw error
        } catch (error: IOException) {
            throw RawHttpError.Unreachable
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun authority(origin: OpdsOrigin): String {
        val standard = if (origin.scheme == "https") 443 else 80
        val host = if (origin.host.contains(':')) "[${origin.host}]" else origin.host
        return if (origin.port == standard) host else "$host:${origin.port}"
    }

    private fun open(origin: OpdsOrigin): Socket {
        val plain = Socket()
        try {
            plain.connect(InetSocketAddress(origin.host, origin.port), timeoutMillis)
            plain.soTimeout = timeoutMillis
            if (origin.scheme != "https") return plain
            val manager = OpdsTrust.PinAwareTrustManager(OpdsTrust.platformManager(), pins, origin.host, refused)
            val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(manager), null) }
            val tls = context.socketFactory.createSocket(plain, origin.host, origin.port, true) as SSLSocket
            tls.startHandshake()
            // The socket does not check the name unless told to. A pinned certificate names the host by the pin.
            val leaf = tls.session.peerCertificates.first() as X509Certificate
            if (!pins.accepts(leaf.described(origin.host).fingerprint, origin.host) && !leaf.names(origin.host)) {
                throw SSLPeerUnverifiedException("certificate is not for ${origin.host}")
            }
            return tls
        } catch (error: Throwable) {
            runCatching { plain.close() }
            if (error is SSLHandshakeException) refused.getAndSet(null)?.let { throw RawHttpError.Untrusted(it) }
            if (error is IOException) throw RawHttpError.Unreachable
            throw error
        }
    }

    private fun read(input: InputStream): RawAnswer {
        val status = line(input)?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: throw RawHttpError.Unreachable
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = line(input) ?: throw RawHttpError.Unreachable
            if (line.isEmpty()) break
            if (headers.size >= MAX_HEADERS) throw RawHttpError.Hostile
            line.split(':', limit = 2).takeIf { it.size == 2 }?.let { headers[it[0].trim().lowercase()] = it[1].trim() }
        }
        val body = when {
            status == 204 || status == 304 -> ByteArray(0)
            headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> chunks(input)
            headers["content-length"] != null -> {
                val length = headers["content-length"]?.toLongOrNull() ?: throw RawHttpError.Hostile
                if (length < 0 || length > maxBodyBytes) throw RawHttpError.Hostile
                exact(input, length.toInt(), toEnd = false)
            }
            else -> exact(input, 0, toEnd = true)
        }
        return RawAnswer(status, headers, body)
    }

    private fun chunks(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val size = line(input)?.substringBefore(';')?.trim()?.toIntOrNull(16) ?: throw RawHttpError.Hostile
            if (size < 0) throw RawHttpError.Hostile
            if (size == 0) return out.toByteArray()
            if (out.size() + size.toLong() > maxBodyBytes) throw RawHttpError.Hostile
            out.write(exact(input, size, toEnd = false))
            line(input)
        }
    }

    /** [count] bytes, or everything to the end of the stream when [toEnd]. A body cut short is not an answer. */
    private fun exact(input: InputStream, count: Int, toEnd: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (toEnd || out.size() < count) {
            val read = input.read(buffer, 0, if (toEnd) buffer.size else minOf(buffer.size, count - out.size()))
            if (read < 0) {
                if (toEnd) break
                throw RawHttpError.Unreachable
            }
            out.write(buffer, 0, read)
            if (out.size() > maxBodyBytes) throw RawHttpError.Hostile
        }
        return out.toByteArray()
    }

    private fun line(input: InputStream): String? {
        val out = StringBuilder()
        while (true) {
            val byte = input.read()
            if (byte < 0) return if (out.isEmpty()) null else out.toString()
            if (byte == '\n'.code) return out.toString().trimEnd('\r')
            if (out.length >= MAX_LINE) throw RawHttpError.Hostile
            out.append(byte.toChar())
        }
    }

    private companion object {
        const val MAX_HEADERS = 100
        const val MAX_LINE = 8 * 1024
    }
}
