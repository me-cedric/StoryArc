package app.storyarc.feature.library

import app.storyarc.core.audiobookshelf.AudiobookshelfClient
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.komga.KomgaAddress
import app.storyarc.core.komga.KomgaClient
import app.storyarc.core.model.AudiobookshelfAccount
import app.storyarc.core.smb.SmbAddress
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/**
 * A server that answers every request with a refusal has failed; it has not got an empty
 * library (task 2.7). The source-read job and the retry schedule only see a failure that
 * reaches [ServerLibrary.read], so a contributor must not turn it into an empty slice.
 * One fake of each kind. iOS `ServerReadFailureTests` is the twin.
 */
class ServerReadFailureTest {

    private lateinit var server: HttpServer
    private val source = UUID.randomUUID()
    private val answers = mutableMapOf<String, String>()
    private val base get() = "http://localhost:${server.address.port}"

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            val body = answers[exchange.requestURI.path]
            val bytes = (body ?: "").toByteArray()
            exchange.sendResponseHeaders(if (body == null) 500 else 200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    @Test
    fun `a Komga server that refuses every series fails the read`() {
        answers["/api/v1/series"] = """
            {"content":[{"id":"S1","libraryId":"L1","name":"a","metadata":{"title":"A"}},
                        {"id":"S2","libraryId":"L1","name":"b","metadata":{"title":"B"}}],
             "number":0,"last":true,"totalElements":2}
        """

        assertThrows(Exception::class.java) {
            runBlocking { KomgaContributor.slice(source, KomgaClient(KomgaAddress.from(base, "key")!!)) }
        }
    }

    @Test
    fun `a Komga series that fails beside one that answers is skipped, not fatal`() = runBlocking {
        answers["/api/v1/series"] = """
            {"content":[{"id":"S1","libraryId":"L1","name":"a","metadata":{"title":"A"}},
                        {"id":"S2","libraryId":"L1","name":"b","metadata":{"title":"B"}}],
             "number":0,"last":true,"totalElements":2}
        """
        answers["/api/v1/series/S1/books"] = """
            {"content":[{"id":"B1","seriesId":"S1","name":"A 1","number":1,
              "media":{"status":"READY","mediaType":"application/zip","pagesCount":8},
              "metadata":{"title":"One","number":"1"}}],"number":0,"last":true,"totalElements":1}
        """

        val slice = KomgaContributor.slice(source, KomgaClient(KomgaAddress.from(base, "key")!!))

        assertEquals(1, slice.publications.size)
    }

    @Test
    fun `an Audiobookshelf server that refuses every library fails the read`() {
        answers["/api/libraries"] =
            """{"libraries":[{"id":"lib_1","name":"Books","mediaType":"book"}]}"""

        assertThrows(Exception::class.java) {
            runBlocking {
                AudiobookshelfContributor.slice(source, AudiobookshelfAccount(base, "root", "tok"), AudiobookshelfClient())
            }
        }
    }

    @Test
    fun `a share whose first listing refuses fails the read`() {
        val address = SmbAddress(host = "nas.local", share = "Comics")

        assertThrows(IOException::class.java) {
            runBlocking {
                SmbContributor.page(source, address, listOf(address.path)) { throw IOException("refused") }
            }
        }
    }

    @Test
    fun `a share folder that fails beside one that answers is skipped, not fatal`() = runBlocking {
        val address = SmbAddress(host = "nas.local", share = "Comics")
        val page = SmbContributor.page(source, address, listOf("a", "b")) { path ->
            if (path == "a") throw IOException("refused") else emptyList()
        }

        assertEquals(emptyList<Any>(), page.slice.publications)
    }

    @Test
    fun `a catalogue that answers with a refusal fails the read`() {
        val page = CataloguePage(title = "Feed", url = "$base/opds", credential = null)

        assertThrows(Exception::class.java) {
            runBlocking { OpdsContributor.page(source, page, CertificatePins(), page.url) }
        }
    }
}
