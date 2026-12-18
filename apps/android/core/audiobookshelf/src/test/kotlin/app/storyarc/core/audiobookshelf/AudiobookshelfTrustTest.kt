package app.storyarc.core.audiobookshelf

import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.model.AudiobookshelfAccount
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
 * `audiobookshelf-server`, "Add an Audiobookshelf server": the server is a place the reader
 * configured, so a private certificate is refused and described until that one certificate is
 * pinned. Same pattern as `KosyncTrustTest`: a real handshake against a self-signed
 * certificate that `keytool` makes for the run.
 */
class AudiobookshelfTrustTest {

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
            if (exchange.requestMethod == "POST") pushed += exchange.requestBody.readBytes().decodeToString()
            val body = """{"libraries":[]}""".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun account() = AudiobookshelfAccount("https://localhost:${server.address.port}", "ada", "tok")

    @Test
    fun `an untrusted certificate is refused and described`() {
        val error = assertThrows(AbsError.Untrusted::class.java) {
            runBlocking { AudiobookshelfClient().libraries(account()) }
        }
        assertEquals("localhost", error.certificate.host)
    }

    @Test
    fun `the same certificate connects once it is pinned, and a body request uses the pin too`() {
        val pins = CertificatePins()
        val refused = assertThrows(AbsError.Untrusted::class.java) {
            runBlocking { AudiobookshelfClient(pins).libraries(account()) }
        }
        pins.pin(refused.certificate.fingerprint, refused.certificate.host)

        runBlocking {
            AudiobookshelfClient(pins).libraries(account())
            AudiobookshelfClient(pins).push(account(), "li_1", 3.0, 10.0, false)
        }

        assertEquals(1, pushed.size)
    }

    @Test
    fun `a pin for another certificate does not connect`() {
        val pins = CertificatePins()
        pins.pin("AA:BB", "localhost")

        assertThrows(AbsError.Untrusted::class.java) {
            runBlocking { AudiobookshelfClient(pins).libraries(account()) }
        }
    }

    private companion object {
        const val PASSWORD = "changeit"
    }
}
