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
}
