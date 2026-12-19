package app.storyarc.feature.library

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.storyarc.core.komga.KomgaAddress
import app.storyarc.core.komga.KomgaExchange
import app.storyarc.core.komga.KomgaSession
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import app.storyarc.core.persistence.KomgaOrigin
import app.storyarc.core.persistence.KomgaProgressStore
import app.storyarc.core.persistence.ProgressStore
import app.storyarc.core.persistence.serverIdentifier
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A book opened from the library reports as one opened from the Komga browser does, once the
 * server has answered for it. iOS's `KomgaSessionTests` asserts the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KomgaSessionTest {
    private val application: Application get() = ApplicationProvider.getApplicationContext()
    private lateinit var server: HttpServer
    private val seen = mutableListOf<String>()
    private var answers = true
    private val sourceId = UUID.randomUUID().toString()
    private val origin = KomgaOrigin(sourceId, "b1", pages = 60)
    private val row = PublicationIdentity(serverIdentifier = origin.serverIdentifier)

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            seen += "${exchange.requestMethod} ${exchange.requestURI.rawPath}"
            exchange.requestBody.readBytes()
            if (exchange.requestMethod == "GET" && answers) {
                val body = """{"id":"b1","name":"b1","media":{"status":"READY","pagesCount":60},""" +
                    """"readProgress":{"page":30,"completed":false}}"""
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.length.toLong())
                exchange.responseBody.write(body.toByteArray())
            } else {
                exchange.sendResponseHeaders(if (exchange.requestMethod == "GET") 500 else 204, -1)
            }
            exchange.close()
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun close(answered: Boolean): Pair<List<String>, Int> = runBlocking {
        answers = answered
        val store = KomgaProgressStore.open(application)
        val progress = ProgressStore.inMemory(application)
        // The origin is filed under the kept file's id; the row, which the reader opens, has the server's.
        store.remember("path:/files/b1/b1.cbz", origin)
        progress.save(KomgaExchange.settled(ReadingProgress(row, ReadingPosition.Page(9, 60), updatedAtEpochMillis = 1)))
        val address = KomgaAddress.from("http://localhost:${server.address.port}", "key")!!
        val session = KomgaSession()

        session.opened(row, address, store, progress)
        assertTrue("The pull wrote: $seen", seen.none { it.startsWith("PATCH") })
        progress.save(ReadingProgress(row, ReadingPosition.Page(34, 60), updatedAtEpochMillis = 2))
        session.closed(row, address, store, progress)
        seen.filter { it.startsWith("PATCH") } to store.unsent().size
    }

    @Test
    fun aSaveAfterAnAnsweredPullIsOneWrite() {
        val (writes, held) = close(answered = true)
        assertEquals(listOf("PATCH /api/v1/books/b1/read-progress"), writes)
        assertEquals(0, held)
    }

    @Test
    fun aSaveBeforeAnyPullWasAnsweredIsHeldAndNothingIsSent() {
        val (writes, held) = close(answered = false)
        assertTrue("Nothing is sent: $writes", writes.isEmpty())
        assertEquals(1, held)
    }
}
