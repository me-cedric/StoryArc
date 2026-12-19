package app.storyarc.core.audiobookshelf

import app.storyarc.core.model.AudiobookshelfAccount
import app.storyarc.core.model.PublicationIdentity
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The client against a local server that answers with the recorded JSON of [AbsFixtures]. */
class AudiobookshelfClientTest {

    private lateinit var server: HttpServer
    private val seen = mutableListOf<String>()
    private var pushed: String? = null

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val authorized = exchange.requestHeaders.getFirst("Authorization") == "Bearer tok123"
            seen += "${exchange.requestMethod} ${exchange.requestURI}"
            val (status, body) = when {
                path == "/login" -> {
                    val sent = exchange.requestBody.readBytes().decodeToString()
                    if (sent.contains("\"password\":\"pw\"")) 200 to AbsFixtures.LOGIN else 401 to "Unauthorized"
                }
                !authorized -> 401 to "Unauthorized"
                path == "/api/libraries" -> 200 to AbsFixtures.LIBRARIES
                path == "/api/libraries/lib_1/items" -> 200 to AbsFixtures.ITEMS
                path == "/api/items/li_1" -> 200 to AbsFixtures.ITEM
                path == "/api/me/sync-local-progress" -> {
                    pushed = exchange.requestBody.readBytes().decodeToString()
                    200 to "OK"
                }
                path == "/api/me/progress/li_1" -> 200 to AbsFixtures.PROGRESS
                else -> 404 to "Not found"
            }
            exchange.sendResponseHeaders(status, body.length.toLong())
            exchange.responseBody.use { it.write(body.toByteArray()) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private val address get() = "http://127.0.0.1:${server.address.port}"
    private fun account(token: String = "tok123") = AudiobookshelfAccount(address, "root", token)

    @Test
    fun `login gives the token and a wrong password is refused`() = runBlocking {
        val account = AudiobookshelfClient().login("$address/", "root", "pw")

        assertEquals(AudiobookshelfAccount(address, "root", "tok123"), account)
        assertThrows(AbsError.Refused::class.java) {
            runBlocking { AudiobookshelfClient().login(address, "root", "nope") }
        }
        Unit
    }

    @Test
    fun `only book libraries are listed`() = runBlocking {
        assertEquals(listOf("lib_1"), AudiobookshelfClient().libraries(account()).map { it.id })
    }

    @Test
    fun `a page of books reads title, author and narrator`() = runBlocking {
        val page = AudiobookshelfClient().items(account(), "lib_1")

        assertEquals(1, page.total)
        val book = page.results.single()
        assertEquals(listOf("Wizards First Rule", "Terry Goodkind", "Sam Tsoutsouvas"), listOf(book.title, book.author, book.narrator))
        assertEquals(12000.946, book.media.duration!!, 0.0001)
        assertTrue(seen.single().contains("limit=50&page=0"))
    }

    @Test
    fun `a book detail holds its files in order and its chapters`() = runBlocking {
        val media = AudiobookshelfClient().item(account(), "li_1").media

        assertEquals(listOf("11" to 100.0, "12" to 200.0), media.audioFiles.map { it.ino to it.duration })
        assertEquals(listOf("One", "Two"), media.chapters.map { it.title })
        assertEquals(150.5, media.chapters[0].end, 0.0)
    }

    @Test
    fun `progress is read, and a book with no record is null`() = runBlocking {
        val client = AudiobookshelfClient()

        assertEquals(AbsProgress(150.0, 300.0, false, 1668330152157), client.progress(account(), "li_1"))
        assertNull(client.progress(account(), "li_9"))
    }

    @Test
    fun `a pull that fails is unanswered and only a not found is an answer of no record`() = runBlocking {
        val origin = AbsOrigin.of("s", absJson.decodeFromString<AbsItem>(AbsFixtures.ITEM))
        val identity = PublicationIdentity(contentDigest = "a")
        server.removeContext("/")
        for (status in listOf(500, 403)) {
            server.createContext("/") { exchange ->
                exchange.sendResponseHeaders(status, -1)
                exchange.close()
            }
            val pulled = AudiobookshelfSync.pull(AudiobookshelfClient(), account(), origin, identity, null)
            assertFalse(pulled.answered)
            server.removeContext("/")
        }
        server.createContext("/") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        val none = AudiobookshelfSync.pull(AudiobookshelfClient(), account(), origin, identity, null)
        assertTrue(none.answered && none.save == null)
    }

    @Test
    fun `a push sends time, duration, fraction and the finished flag`() = runBlocking {
        AudiobookshelfClient().push(account(), "li_1", 75.0, 300.0, false)

        assertEquals("POST /api/me/sync-local-progress", seen.single())
        val body = pushed!!
        assertTrue(body, body.contains("\"libraryItemId\":\"li_1\"") && body.contains("\"currentTime\":75.0") && body.contains("\"progress\":0.25") && body.contains("\"isFinished\":false"))
    }

    @Test
    fun `an expired token is refused and an unreadable answer is unreachable`() {
        assertThrows(AbsError.Refused::class.java) { runBlocking { AudiobookshelfClient().libraries(account("old")) } }
        server.removeContext("/")
        server.createContext("/") { exchange ->
            exchange.sendResponseHeaders(200, 4)
            exchange.responseBody.use { it.write("nope".toByteArray()) }
        }
        assertThrows(AbsError.Unreachable::class.java) { runBlocking { AudiobookshelfClient().libraries(account()) } }
    }

    @Test
    fun `a token with a line break is refused and nothing is sent`() {
        assertThrows(AbsError.Refused::class.java) {
            runBlocking { AudiobookshelfClient().libraries(account("tok\r\nX-Evil: 1")) }
        }
        assertTrue(seen.isEmpty())
    }

    @Test
    fun `a closed port is unreachable`() {
        val port = server.address.port
        server.stop(0)

        assertThrows(AbsError.Unreachable::class.java) {
            runBlocking { AudiobookshelfClient().libraries(AudiobookshelfAccount("http://127.0.0.1:$port", "root", "t")) }
        }
    }

    @Test
    fun `a redirect is not followed and the token reaches no other origin`() {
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
                exchange.responseHeaders.add("Location", "http://127.0.0.1:${other.address.port}/api/libraries")
                exchange.sendResponseHeaders(302, -1)
                exchange.close()
            }

            assertThrows(AbsError.Unreachable::class.java) { runBlocking { AudiobookshelfClient().libraries(account()) } }
            assertEquals(0, reached)
        } finally {
            other.stop(0)
        }
    }

    @Test
    fun `an address that is not http or https, or http to a public host, sends nothing`() {
        for (bad in listOf("file:///etc/hosts", "ftp://abs.example.test", "http://abs.example.test", "abs.example.test", "")) {
            assertFalse(bad, AbsAddress.accepts(bad))
            assertThrows(AbsError.Unreachable::class.java) {
                runBlocking { AudiobookshelfClient().login(bad, "root", "pw") }
            }
        }
        for (good in listOf("https://abs.example.test", "http://192.168.1.4:13378", "http://nas.local", "HTTP://localhost:13378")) {
            assertTrue(good, AbsAddress.accepts(good))
        }
    }

    @Test
    fun `a JSON answer over four mebibytes is no answer, and so is a cover over eight`() {
        server.removeContext("/")
        server.createContext("/") { exchange ->
            val body = ByteArray(8 * 1024 * 1024 + 1) { ' '.code.toByte() }
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        assertThrows(AbsError.Unreachable::class.java) { runBlocking { AudiobookshelfClient().libraries(account()) } }
        assertThrows(AbsError.Unreachable::class.java) { runBlocking { AudiobookshelfClient().cover(account(), "li_1") } }
    }
}
