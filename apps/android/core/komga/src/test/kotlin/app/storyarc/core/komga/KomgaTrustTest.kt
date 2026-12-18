package app.storyarc.core.komga

import app.storyarc.core.catalogue.CertificatePins
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.io.FileInputStream
import java.net.InetSocketAddress
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * `komga-server`, certificate trust: a server with a private certificate is refused with the
 * certificate described, before any request or key reaches it, and is read once that one
 * certificate is pinned. A real handshake against a self-signed certificate that `keytool`
 * makes for the run.
 */
class KomgaTrustTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: HttpsServer
    private val seenKeys = mutableListOf<String?>()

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
            seenKeys += exchange.requestHeaders.getFirst("X-API-Key")
            val body = """{"email":"ada@example.com"}""".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun client(pins: CertificatePins) =
        KomgaClient(KomgaAddress.from("https://localhost:${server.address.port}", "s3cret")!!, pins)

    @Test
    fun anUntrustedCertificateIsRefusedBeforeAnyRequestOrKeyIsSent() {
        val error = assertThrows(KomgaError.Untrusted::class.java) { runBlocking { client(CertificatePins()).connect() } }
        assertEquals("localhost", error.certificate.host)
        assertTrue("the server saw a request: $seenKeys", seenKeys.isEmpty())
    }

    @Test
    fun theSameCertificateConnectsOnceItIsPinned() {
        val pins = CertificatePins()
        val refused = assertThrows(KomgaError.Untrusted::class.java) { runBlocking { client(pins).connect() } }
        pins.pin(refused.certificate.fingerprint, refused.certificate.host)

        assertEquals("ada@example.com", runBlocking { client(pins).connect() }.username)
        assertEquals(listOf<String?>("s3cret"), seenKeys)
    }

    @Test
    fun aPinForAnotherCertificateDoesNotConnect() {
        val pins = CertificatePins().apply { pin("AA:BB", "localhost") }
        assertThrows(KomgaError.Untrusted::class.java) { runBlocking { client(pins).connect() } }
        assertTrue(seenKeys.isEmpty())
    }

    private companion object {
        const val PASSWORD = "changeit"
    }
}
