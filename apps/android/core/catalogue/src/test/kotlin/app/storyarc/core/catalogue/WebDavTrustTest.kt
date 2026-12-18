package app.storyarc.core.catalogue

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.URI
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * `network-share`, *WebDAV transport*: a server with a private certificate is refused with the
 * certificate described, and is read once that one certificate is pinned. A real TLS handshake
 * against a self-signed certificate that `keytool` makes for the run, as `KavitaTrustTest` does,
 * through the hand-written socket client.
 */
class WebDavTrustTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: HttpsServer
    private val seen = mutableListOf<String?>()

    @Before
    fun start() {
        val store = File(folder.root, "server.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val made = ProcessBuilder(
            keytool, "-genkeypair", "-alias", "s", "-keyalg", "RSA", "-keysize", "2048",
            "-dname", "CN=localhost", "-ext", "san=dns:localhost", "-validity", "2",
            "-storetype", "PKCS12", "-keystore", store.path, "-storepass", PASSWORD,
        ).redirectErrorStream(true).start()
        made.inputStream.readBytes()
        assertEquals(0, made.waitFor())

        val keys = KeyStore.getInstance("PKCS12").apply { FileInputStream(store).use { load(it, PASSWORD.toCharArray()) } }
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(keys, PASSWORD.toCharArray()) }
        val context = SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        server = HttpsServer.create(InetSocketAddress("localhost", 0), 0)
        server.httpsConfigurator = HttpsConfigurator(context)
        server.createContext("/") { exchange ->
            seen += exchange.requestHeaders.getFirst("Authorization")
            val body = LISTING.toByteArray()
            exchange.sendResponseHeaders(207, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun address() = WebDavAddress.parse("https://localhost:${server.address.port}/dav", "ann", "s3cret")!!

    @Test
    fun `an untrusted certificate is refused and described before any request is sent`() {
        val error = assertThrows(WebDavError.Untrusted::class.java) {
            runBlocking { WebDavClient(address(), CertificatePins()).list() }
        }
        assertEquals("localhost", error.certificate.host)
        // The handshake fails first, so neither the request nor the password reached the server.
        assertTrue("the server saw a request: $seen", seen.isEmpty())
    }

    @Test
    fun `the same certificate lists once it is pinned, and the password goes only then`() {
        val pins = CertificatePins()
        val refused = assertThrows(WebDavError.Untrusted::class.java) {
            runBlocking { WebDavClient(address(), pins).list() }
        }
        assertTrue(seen.isEmpty())
        pins.pin(refused.certificate.fingerprint, refused.certificate.host)

        val entries = runBlocking { WebDavClient(address(), pins).list() }

        assertEquals(listOf("Issue 1.cbz"), entries.map { it.name })
        assertEquals(1, seen.size)
        assertEquals(address().credential?.header, seen.single())
    }

    @Test
    fun `a pin for another certificate does not connect`() {
        val pins = CertificatePins()
        pins.pin("AA:BB", "localhost")

        assertThrows(WebDavError.Untrusted::class.java) {
            runBlocking { WebDavClient(address(), pins).list() }
        }
        assertNull(seen.firstOrNull())
    }

    /** Why the client writes its own request: the platform connection has no `PROPFIND`. */
    @Test
    fun `HttpURLConnection refuses the method name PROPFIND`() {
        val connection = URI("http://localhost/").toURL().openConnection() as HttpURLConnection
        assertThrows(ProtocolException::class.java) { connection.requestMethod = "PROPFIND" }
    }

    private companion object {
        const val PASSWORD = "changeit"

        val LISTING = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">""" +
            """<d:response><d:href>/dav/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>""" +
            """<d:response><d:href>/dav/Issue%201.cbz</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>12</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>""" +
            "</d:multistatus>"
    }
}
