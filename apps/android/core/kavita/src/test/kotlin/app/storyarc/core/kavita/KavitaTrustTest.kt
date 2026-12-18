package app.storyarc.core.kavita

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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * `kavita-server`, "Kavita certificate trust": a server with a private certificate is
 * refused with the certificate described, and accepted once that one certificate is pinned.
 *
 * A real handshake against a self-signed certificate that `keytool` makes for the run, so no
 * key is kept in the repository.
 */
class KavitaTrustTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: HttpsServer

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
            val body = """{"username":"ada","token":"t"}""".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun address() = KavitaAddress("https://localhost:${server.address.port}", "key")

    @Test
    fun `an untrusted certificate is refused and described`() {
        val error = assertThrows(KavitaError.Untrusted::class.java) {
            runBlocking { KavitaClient(address(), CertificatePins()).connect() }
        }
        assertEquals("localhost", error.certificate.host)
    }

    @Test
    fun `the same certificate connects once it is pinned`() {
        val pins = CertificatePins()
        val refused = assertThrows(KavitaError.Untrusted::class.java) {
            runBlocking { KavitaClient(address(), pins).connect() }
        }
        pins.pin(refused.certificate.fingerprint, refused.certificate.host)

        val identity = runBlocking { KavitaClient(address(), pins).connect() }

        assertEquals("ada", identity.username)
    }

    @Test
    fun `a request with a body uses the pin too`() {
        val pins = CertificatePins()
        val refused = assertThrows(KavitaError.Untrusted::class.java) {
            runBlocking { KavitaClient(address(), pins).connect() }
        }
        pins.pin(refused.certificate.fingerprint, refused.certificate.host)

        val answer = runBlocking { KavitaClient(address(), pins).listing("Series/all", "{}") }

        assertEquals(true, answer.isNotEmpty())
    }

    @Test
    fun `a pin for another certificate does not connect`() {
        val pins = CertificatePins()
        pins.pin("AA:BB", "localhost")

        assertThrows(KavitaError.Untrusted::class.java) {
            runBlocking { KavitaClient(address(), pins).connect() }
        }
    }

    private companion object {
        const val PASSWORD = "changeit"
    }
}
