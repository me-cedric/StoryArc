package app.storyarc.core.kosync

import app.storyarc.core.model.KosyncAccount
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/** The client against a local server that answers as `scripts/kosync-server.mjs` does. */
class KosyncClientTest {

    private lateinit var server: HttpServer
    private val held = mutableMapOf<String, String>()
    private var seenUser: String? = null

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            seenUser = exchange.requestHeaders.getFirst("x-auth-user")
            val path = exchange.requestURI.path
            val (status, body) = when {
                exchange.requestHeaders.getFirst("x-auth-key") != "key" -> 401 to "{}"
                path == "/users/auth" -> 200 to """{"authorized":"OK"}"""
                exchange.requestMethod == "PUT" -> {
                    held["abc"] = exchange.requestBody.readBytes().decodeToString()
                    200 to "{}"
                }
                path == "/syncs/progress/abc" ->
                    200 to """{"document":"abc","progress":"7","percentage":0.5,"device":"KOReader","device_id":"x"}"""
                path == "/syncs/progress/unknown" -> 200 to "{}"
                else -> 404 to "{}"
            }
            exchange.sendResponseHeaders(status, body.length.toLong())
            exchange.responseBody.use { it.write(body.toByteArray()) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun client(key: String = "key") =
        KosyncClient(KosyncAccount("http://127.0.0.1:${server.address.port}", "ada", key, "device"))

    @Test
    fun `a pulled record is parsed, and an unknown book is no record`() = runBlocking {
        client().authorize()

        assertEquals(KosyncRemote("abc", "7", 0.5, "KOReader", "x"), client().progress("abc"))
        assertNull(client().progress("unknown"))
        assertNull(client().progress("never-seen"))
        assertEquals("ada", seenUser)
    }

    @Test
    fun `a push sends the position the server will hand back`() = runBlocking {
        client().push("abc", "3", 0.25)

        assertEquals(true, held.getValue("abc").contains(""""progress":"3""""))
    }

    @Test
    fun `a wrong key is refused, and a closed port is unreachable`() {
        assertThrows(KosyncError.Refused::class.java) { runBlocking { client("wrong").authorize() } }
        val port = server.address.port
        server.stop(0)

        assertThrows(KosyncError.Unreachable::class.java) {
            runBlocking { KosyncClient(KosyncAccount("http://127.0.0.1:$port", "ada", "key", "d")).authorize() }
        }
    }

    @Test
    fun `a pull gives up after four seconds on a server that stalls`() {
        server.removeContext("/")
        server.createContext("/") { exchange ->
            Thread.sleep(6_000)
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        val started = System.nanoTime()

        assertThrows(KosyncError.Unreachable::class.java) { runBlocking { client().progress("abc") } }

        assertEquals(true, (System.nanoTime() - started) / 1_000_000 < 5_500)
    }

    @Test
    fun `a redirect is not followed and sends no key to the other origin`() {
        val other = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var reached = 0
        other.createContext("/") { exchange ->
            reached++
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        other.start()
        try {
            server.removeContext("/")
            server.createContext("/") { exchange ->
                exchange.responseHeaders.add("Location", "http://127.0.0.1:${other.address.port}/syncs/progress/abc")
                exchange.sendResponseHeaders(302, -1)
                exchange.close()
            }

            assertThrows(KosyncError.Unreachable::class.java) { runBlocking { client().progress("abc") } }
            assertEquals(0, reached)
        } finally {
            other.stop(0)
        }
    }

    @Test
    fun `an address that is not http or https, or sends the key in clear to a public host, is unreachable and no crash`() {
        for (address in listOf("file:///etc/hosts", "ftp://sync.example.test", "http://sync.example.test", "sync.example.test", "")) {
            assertEquals(address, false, KosyncAddress.accepts(address))
            assertThrows(KosyncError.Unreachable::class.java) {
                runBlocking { KosyncClient(KosyncAccount(address, "ada", "key", "d")).push("abc", "1", 0.1) }
            }
        }
        for (address in listOf("https://sync.example.test", "http://192.168.1.4:5002", "http://nas.local", "HTTP://localhost:5002")) {
            assertEquals(address, true, KosyncAddress.accepts(address))
        }
    }

    @Test
    fun `an answer over one mebibyte is no answer`() {
        server.removeContext("/")
        server.createContext("/") { exchange ->
            val body = ByteArray(1024 * 1024 + 1) { ' '.code.toByte() }
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        assertThrows(KosyncError.Unreachable::class.java) { runBlocking { client().progress("abc") } }
    }
}
