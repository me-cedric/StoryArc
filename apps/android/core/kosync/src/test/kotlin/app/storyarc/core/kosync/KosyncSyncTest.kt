package app.storyarc.core.kosync

import app.storyarc.core.model.KosyncAccount
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `reading-progress`, "Pull on open" and "Push on save": what a pull keeps and what it sends. */
class KosyncSyncTest {

    private val identity = PublicationIdentity(contentDigest = "d")
    private val now = 1_000L

    private fun remote(percentage: Double, progress: String = "") = KosyncRemote("doc", progress, percentage, "KOReader", "x")

    private fun local(position: ReadingPosition) = ReadingProgress(identity, position, updatedAtEpochMillis = 5)

    @Test
    fun `a server ahead moves a page position and marks it synced`() {
        val settled = KosyncSync.settle(remote(0.5, "6"), local(ReadingPosition.Page(1, 11)), ReadingPosition.Page(0, 11), identity, now)

        assertEquals(ReadingPosition.Page(5, 11), settled.save?.position)
        assertEquals(settled.save?.position, settled.save?.syncedPosition)
        assertEquals(now, settled.save?.updatedAtEpochMillis)
        assertNull(settled.push)
    }

    @Test
    fun `a server behind keeps the local record and sends it`() {
        val record = local(ReadingPosition.Page(8, 11))

        val settled = KosyncSync.settle(remote(0.2), record, ReadingPosition.Page(0, 11), identity, now)

        assertNull(settled.save)
        assertEquals(record, settled.push)
    }

    @Test
    fun `a reflowable adoption drops the local locator so the fraction is what reopens`() {
        val record = local(ReadingPosition.Reflowable(0.1, "{\"href\":\"a\"}"))

        val settled = KosyncSync.settle(remote(0.6), record, ReadingPosition.Reflowable(0.0, ""), identity, now)

        assertEquals(ReadingPosition.Reflowable(0.6, ""), settled.save?.position)
    }

    @Test
    fun `a book with no local record adopts a server ahead and never sends the stand-in`() {
        val fallback = ReadingPosition.Page(0, 11)

        assertEquals(ReadingPosition.Page(10, 11), KosyncSync.settle(remote(1.0, "11"), null, fallback, identity, now).save?.position)
        val behind = KosyncSync.settle(remote(0.0), null, fallback, identity, now)
        assertNull(behind.save)
        assertNull(behind.push)
    }

    @Test
    fun `the same place on both sides changes nothing`() {
        val settled = KosyncSync.settle(remote(0.5), local(ReadingPosition.Page(5, 11)), ReadingPosition.Page(0, 11), identity, now)

        assertNull(settled.save)
        assertNull(settled.push)
    }

    // A pull that did not hear from the server must not let the reader's position 0 overwrite it.

    private fun ask(status: Int, body: String, path: String, hadLocal: Boolean): KosyncRemote? {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val client = KosyncClient(KosyncAccount("http://127.0.0.1:${server.address.port}", "ada", "key", "d"))
            return runBlocking { KosyncSync.ask(client, path, "doc", hadLocal) }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `an answered pull lets the book push, whether the server has a record or not`() {
        assertEquals(false, KosyncSync.mayPush("/books/a.cbz"))
        assertEquals(0.5, ask(200, """{"document":"doc","progress":"6","percentage":0.5}""", "/books/a.cbz", false)?.percentage)
        assertEquals(true, KosyncSync.mayPush("/books/a.cbz"))

        assertNull(ask(404, "{}", "/books/b.cbz", false))
        assertEquals(true, KosyncSync.mayPush("/books/b.cbz"))
    }

    @Test
    fun `a pull that failed does not let a book without a local record push`() {
        assertNull(ask(500, "{}", "/books/c.cbz", false))
        assertEquals(false, KosyncSync.mayPush("/books/c.cbz"))
    }

    @Test
    fun `a pull that failed still lets a book push when a local record existed before`() {
        assertNull(ask(500, "{}", "/books/d.cbz", true))
        assertEquals(true, KosyncSync.mayPush("/books/d.cbz"))
    }
}
