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

/** Why a folder could not be listed. Each case is a sentence the add sheet can say. */
sealed class WebDavError(message: String) : IOException(message) {
    /** Nothing answered. A normal state, drawn grey. */
    data object Unreachable : WebDavError("host unreachable")

    /** 401 or 403. The one case a reader has to act on. */
    data object Unauthorized : WebDavError("authentication rejected")

    /** 404. */
    data object NotFound : WebDavError("folder not found")

    /** The server answered, but not with a `207 Multi-Status`. */
    data class NotWebDav(val status: Int) : WebDavError("not a WebDAV server: http $status")

    /** Basic credentials were about to travel in clear text to a host off the local network. */
    data object ClearTextCredentials : WebDavError("credentials refused over http")

    /** A document type, too many entries, or too large an answer. */
    data object Hostile : WebDavError("answer refused")

    /** The certificate is not trusted. Carries it, so the reader can be asked to pin it. */
    data class Untrusted(val certificate: UntrustedCertificate) : WebDavError("untrusted certificate")
}

/**
 * Lists WebDAV folders: one `PROPFIND` with `Depth: 1` each.
 *
 * `HttpURLConnection` refuses the method name `PROPFIND`, and the app has no HTTP library, so
 * this writes the one request it needs on a socket and reads the answer: status line, headers,
 * and a body of `Content-Length`, chunks, or until the server closes. No keep-alive, and no
 * redirect to another origin. A file is not read here. Streaming and downloading go through
 * `SourceRangeTransport` and `OpdsClient`, which already send this source's credential and apply
 * its certificate pins.
 */
class WebDavClient(
    val address: WebDavAddress,
    val pins: CertificatePins = CertificatePins(),
    private val timeoutMillis: Int = 20_000,
) {
    private val refused = AtomicReference<UntrustedCertificate?>(null)

    /** The certificate refused since this was last asked, for the pin prompt. */
    fun lastRefusedCertificate(): UntrustedCertificate? = refused.getAndSet(null)

    /** Lists the folder at the server [path], or the address's own folder. */
    suspend fun list(path: String = address.rootPath): List<WebDavEntry> = withContext(Dispatchers.IO) {
        if (address.refusesClearTextCredentials) throw WebDavError.ClearTextCredentials
        var target = path
        repeat(MAX_REDIRECTS + 1) {
            val answer = request(target)
            when (answer.status) {
                207 -> return@withContext WebDavListing.parse(answer.body, target, address.origin)
                301, 302, 307, 308 -> {
                    // A Location with a space or a brace is not a URI: it is no answer, not a crash.
                    val moved = answer.location?.let { runCatching { URI(address.url(target)).resolve(it) }.getOrNull() }
                    if (moved == null || OpdsOrigin.of(moved.toString()) != address.origin) {
                        throw WebDavError.NotWebDav(answer.status)
                    }
                    target = moved.path
                }
                401, 403 -> throw WebDavError.Unauthorized
                404 -> throw WebDavError.NotFound
                else -> throw WebDavError.NotWebDav(answer.status)
            }
        }
        throw WebDavError.NotWebDav(LOOP)
    }

    private class Answer(val status: Int, val location: String?, val body: ByteArray)

    private fun request(path: String): Answer {
        val origin = address.origin
        val socket = open(origin)
        try {
            val query = address.url(path).substringAfter(address.authority())
            val headers = buildString {
                append("PROPFIND $query HTTP/1.1\r\n")
                append("Host: ${address.authority()}\r\n")
                append("Depth: 1\r\nContent-Type: application/xml\r\nAccept: application/xml\r\n")
                append("Content-Length: ${PROPFIND_BODY.size}\r\nConnection: close\r\nUser-Agent: StoryArc\r\n")
                address.credential?.let { append("Authorization: ${it.header}\r\n") }
                append("\r\n")
            }
            socket.getOutputStream().apply {
                write(headers.toByteArray(Charsets.ISO_8859_1))
                write(PROPFIND_BODY)
                flush()
            }
            return read(socket.getInputStream().buffered())
        } catch (error: SSLHandshakeException) {
            refused.get()?.let { throw WebDavError.Untrusted(it) }
            throw WebDavError.Unreachable
        } catch (error: WebDavError) {
            throw error
        } catch (error: IOException) {
            throw WebDavError.Unreachable
        } finally {
            runCatching { socket.close() }
        }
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
            // A certificate the reader pinned names this host by the pin. Any other one has to
            // name it itself, which the socket does not check unless it is told to.
            val leaf = tls.session.peerCertificates.first() as X509Certificate
            if (!pins.accepts(leaf.described(origin.host).fingerprint, origin.host) && !leaf.names(origin.host)) {
                throw SSLPeerUnverifiedException("certificate is not for ${origin.host}")
            }
            return tls
        } catch (error: Throwable) {
            runCatching { plain.close() }
            if (error is SSLHandshakeException) {
                refused.get()?.let { throw WebDavError.Untrusted(it) }
            }
            if (error is IOException) throw WebDavError.Unreachable
            throw error
        }
    }

    private fun read(input: InputStream): Answer {
        val status = line(input)?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: throw WebDavError.Unreachable
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = line(input) ?: throw WebDavError.Unreachable
            if (line.isEmpty()) break
            if (headers.size >= MAX_HEADERS) throw WebDavError.Hostile
            line.split(':', limit = 2).takeIf { it.size == 2 }?.let { headers[it[0].trim().lowercase()] = it[1].trim() }
        }
        val body = when {
            headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> chunks(input)
            headers["content-length"] != null -> {
                val length = headers["content-length"]?.toLongOrNull() ?: throw WebDavError.Hostile
                if (length < 0 || length > MAX_BODY_BYTES) throw WebDavError.Hostile
                exact(input, length.toInt())
            }
            else -> exact(input, MAX_BODY_BYTES.toInt(), toEnd = true)
        }
        return Answer(status, headers["location"], body)
    }

    private fun chunks(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val size = line(input)?.substringBefore(';')?.trim()?.toIntOrNull(16) ?: throw WebDavError.Hostile
            if (size < 0) throw WebDavError.Hostile
            if (size == 0) return out.toByteArray()
            if (out.size() + size.toLong() > MAX_BODY_BYTES) throw WebDavError.Hostile
            out.write(exact(input, size))
            line(input)
        }
    }

    /** [count] bytes, or everything up to [count] when [toEnd]. A body that is cut short is not an answer. */
    private fun exact(input: InputStream, count: Int, toEnd: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (toEnd || out.size() < count) {
            val read = input.read(buffer, 0, if (toEnd) buffer.size else minOf(buffer.size, count - out.size()))
            if (read < 0) {
                if (toEnd) break
                throw WebDavError.Unreachable
            }
            out.write(buffer, 0, read)
            if (out.size() > MAX_BODY_BYTES) throw WebDavError.Hostile
        }
        return out.toByteArray()
    }

    /** One line, without its line ending, or null at the end of the stream. */
    private fun line(input: InputStream): String? {
        val out = StringBuilder()
        while (true) {
            val byte = input.read()
            if (byte < 0) return if (out.isEmpty()) null else out.toString()
            if (byte == '\n'.code) return out.toString().trimEnd('\r')
            if (out.length >= MAX_LINE) throw WebDavError.Hostile
            out.append(byte.toChar())
        }
    }

    private companion object {
        const val MAX_REDIRECTS = 3
        const val MAX_HEADERS = 100
        const val MAX_LINE = 8 * 1024
        const val MAX_BODY_BYTES = 4L * 1024 * 1024
        const val LOOP = 310

        val PROPFIND_BODY = (
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/></d:prop></d:propfind>"
            ).toByteArray()
    }
}

/**
 * Whether the certificate names [host], by its subject alternative names, or by its common name
 * when it has no DNS name at all. A wildcard stands for one leftmost label.
 */
internal fun X509Certificate.names(host: String): Boolean {
    val alternatives = subjectAlternativeNames.orEmpty().mapNotNull { entry ->
        val type = entry[0] as? Int
        val value = entry[1] as? String
        if (type == DNS_NAME || type == IP_ADDRESS) type to value else null
    }
    fun matches(pattern: String): Boolean {
        val p = pattern.lowercase()
        if (!p.startsWith("*.")) return p == host
        return host.substringAfter('.', "") == p.removePrefix("*.") && host.contains('.')
    }
    if (alternatives.isNotEmpty()) return alternatives.any { (_, value) -> value != null && matches(value) }
    val common = Regex("CN=([^,]+)").find(subjectX500Principal.getName("RFC2253"))?.groupValues?.get(1)
    return common != null && matches(common)
}

private const val DNS_NAME = 2
private const val IP_ADDRESS = 7
