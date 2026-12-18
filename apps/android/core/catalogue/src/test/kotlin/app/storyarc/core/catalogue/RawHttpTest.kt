package app.storyarc.core.catalogue

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/** [RawHttp] against a real server on the loopback interface. */
class RawHttpTest {
    private lateinit var server: HttpServer
    private var status = 200
    private var reply = "ok".toByteArray()
    private var chunked = false
    private var location: String? = null
    private var seenMethod: String? = null
    private var seenTarget: String? = null
    private var seenKey: String? = null
    private var seenBody: String? = null

    private val base get() = "http://localhost:${server.address.port}"
    private fun send(method: String, path: String, body: String? = null, http: RawHttp = RawHttp()) = runBlocking {
        http.send(method, base + path, mapOf("X-API-Key" to "k"), body?.toByteArray())
    }

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            seenMethod = exchange.requestMethod
            seenTarget = exchange.requestURI.rawPath + (exchange.requestURI.rawQuery?.let { "?$it" } ?: "")
            seenKey = exchange.requestHeaders.getFirst("X-API-Key")
            seenBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            location?.let { exchange.responseHeaders.add("Location", it) }
            exchange.sendResponseHeaders(status, if (status == 204) -1 else if (chunked) 0L else reply.size.toLong())
            if (status != 204) exchange.responseBody.use { it.write(reply) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    @Test
    fun aPatchCarriesItsVerbHeaderAndBody() {
        status = 204
        val answer = send("PATCH", "/api/v1/books/b1/read-progress?x=1", """{"page":3}""")
        assertEquals(204, answer.status)
        assertEquals("PATCH", seenMethod)
        assertEquals("/api/v1/books/b1/read-progress?x=1", seenTarget)
        assertEquals("k", seenKey)
        assertEquals("""{"page":3}""", seenBody)
    }

    @Test
    fun aSizedAnswerAndAChunkedAnswerAreRead() {
        assertArrayEquals("ok".toByteArray(), send("GET", "/").body)
        chunked = true
        assertArrayEquals("ok".toByteArray(), send("GET", "/").body)
    }

    @Test
    fun aRedirectIsAnAnswerAndIsNotFollowed() {
        status = 302
        location = "http://other.example/steal"
        val answer = send("GET", "/")
        assertEquals(302, answer.status)
        assertEquals("http://other.example/steal", answer.headers["location"])
        assertNull(seenBody?.takeIf { it.isNotEmpty() })
    }

    @Test
    fun anAnswerOverTheCapIsRefused() {
        reply = ByteArray(100)
        assertThrows(RawHttpError.Hostile::class.java) { send("GET", "/", http = RawHttp(maxBodyBytes = 10)) }
        chunked = true
        assertThrows(RawHttpError.Hostile::class.java) { send("GET", "/", http = RawHttp(maxBodyBytes = 10)) }
    }

    @Test
    fun anAddressThatIsNotWebIsRefusedAndNothingAnswersIsUnreachable() {
        assertThrows(RawHttpError.BadUrl::class.java) {
            runBlocking { RawHttp().send("GET", "ftp://localhost/x") }
        }
        server.stop(0)
        assertThrows(RawHttpError.Unreachable::class.java) { send("GET", "/") }
    }

    @Test
    fun aHeaderWithALineBreakIsNotSent() {
        assertThrows(RawHttpError.BadUrl::class.java) {
            runBlocking { RawHttp().send("GET", "$base/", mapOf("X-API-Key" to "a\r\nX-Evil: 1")) }
        }
        assertThrows(RawHttpError.BadUrl::class.java) {
            runBlocking { RawHttp().send("GET", "$base/", mapOf("X-Evil\n" to "1")) }
        }
        assertThrows(RawHttpError.BadUrl::class.java) {
            runBlocking { RawHttp().send("GET\r\nX: 1", "$base/") }
        }
    }
}
