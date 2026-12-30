package app.storyarc.core.kavita

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * `background-activity`: a chapter fetched to be opened reports the bytes it has received and the
 * size the server stated, so the indicator can show a percentage.
 */
class KavitaChapterProgressTest {
    private lateinit var server: HttpServer
    private val body = ByteArray(200_000) { (it % 251).toByte() }

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            if (exchange.requestURI.path.endsWith("/Plugin/authenticate")) {
                val json = """{"username":"ada","token":"t"}""".toByteArray()
                exchange.sendResponseHeaders(200, json.size.toLong())
                exchange.responseBody.use { it.write(json) }
            } else {
                exchange.responseHeaders.add("Content-Type", "application/zip")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    @Test
    fun `the callback sees the bytes received and the stated size`() = runBlocking {
        val client = KavitaClient(KavitaAddress("http://localhost:${server.address.port}", "key"))
        val part = File.createTempFile("chapter", ".part")
        val seen = mutableListOf<Pair<Long, Long>>()
        client.chapterToFile(7, part) { received, total -> seen += received to total }
        assertTrue(seen.isNotEmpty())
        assertEquals(body.size.toLong(), seen.last().first)
        assertEquals(body.size.toLong(), seen.last().second)
        assertTrue(seen.zipWithNext().all { (a, b) -> b.first >= a.first })
        assertEquals(body.size.toLong(), part.length())
        part.delete()
        Unit
    }
}
