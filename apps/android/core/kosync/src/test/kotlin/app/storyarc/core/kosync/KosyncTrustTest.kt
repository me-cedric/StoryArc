package app.storyarc.core.kosync

import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.model.KosyncAccount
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
 * `reading-progress`, "Sync through a KOReader sync server": the server is a place the reader
 * configured, so a private certificate is refused and described until that one certificate is
 * pinned. The same pattern as `KavitaTrustTest`: a real handshake against a self-signed
 * certificate that `keytool` makes for the run.
 */
class KosyncTrustTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: HttpsServer
    private val pushed = mutableListOf<String>()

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
            if (exchange.requestMethod == "PUT") pushed += exchange.requestBody.readBytes().decodeToString()
            val body = """{"authorized":"OK"}""".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun account() = KosyncAccount("https://localhost:${server.address.port}", "ada", "key", "device")

    @Test
    fun `an untrusted certificate is refused and described`() {
        val error = assertThrows(KosyncError.Untrusted::class.java) {
            runBlocking { KosyncClient(account()).authorize() }
        }
        assertEquals("localhost", error.certificate.host)
    }

    @Test
    fun `the same certificate connects once it is pinned, and a body request uses the pin too`() {
        val pins = CertificatePins()
        val refused = assertThrows(KosyncError.Untrusted::class.java) {
            runBlocking { KosyncClient(account(), pins).authorize() }
        }
        pins.pin(refused.certificate.fingerprint, refused.certificate.host)

        runBlocking {
            KosyncClient(account(), pins).authorize()
            KosyncClient(account(), pins).push("doc", "3", 0.5)
        }

        assertEquals(1, pushed.size)
    }

    @Test
    fun `a pin for another certificate does not connect`() {
        val pins = CertificatePins()
        pins.pin("AA:BB", "localhost")

        assertThrows(KosyncError.Untrusted::class.java) {
            runBlocking { KosyncClient(account(), pins).authorize() }
        }
    }

    private companion object {
        const val PASSWORD = "changeit"
    }
}
