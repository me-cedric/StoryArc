package app.storyarc.feature.library

import app.storyarc.core.audiobookshelf.AudiobookshelfClient
import app.storyarc.core.komga.KomgaAddress
import app.storyarc.core.komga.KomgaClient
import app.storyarc.core.model.AudiobookshelfAccount
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * What a Komga or an Audiobookshelf server puts in the library.
 *
 * `library-browsing` asks for "publications from every configured source", and a configured
 * server is not a place to go. Both kinds were left out of [ServerLibrary] and read "0 titles"
 * for ever. iOS's `ServerBookContributorTests` makes the same claims, against recorded JSON.
 */
class ServerBookContributorTest {

    private lateinit var server: HttpServer
    private val source = UUID.randomUUID()
    private val answers = mutableMapOf<String, String>()

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            val body = answers[exchange.requestURI.path]
            val bytes = (body ?: "").toByteArray()
            exchange.sendResponseHeaders(if (body == null) 404 else 200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private val base get() = "http://localhost:${server.address.port}"

    @Test
    fun `a Komga book is a library row with a server identity and no path`() = runBlocking {
        answers["/api/v1/series"] = """
            {"content":[{"id":"S1","libraryId":"L1","name":"saga","metadata":{"title":"Saga"}}],
             "number":0,"last":true,"totalElements":1}
        """
        answers["/api/v1/series/S1/books"] = """
            {"content":[{"id":"B1","seriesId":"S1","name":"Saga 1","number":1,
              "media":{"status":"READY","mediaType":"application/zip","pagesCount":32},
              "metadata":{"title":"Chapter One","number":"1"}},
             {"id":"B2","seriesId":"S1","name":"Broken","media":{"status":"ERROR"}}],
             "number":0,"last":true,"totalElements":2}
        """
        val client = KomgaClient(KomgaAddress.from(base, "key")!!)

        val slice = KomgaContributor.slice(source, client)

        val row = slice.publications.single()
        assertEquals(source, row.identity.serverIdentifier?.sourceId)
        assertEquals("book:B1", row.identity.serverIdentifier?.remoteId)
        assertNull(row.identity.normalizedPath)
        assertEquals("Chapter One", row.displayTitle)
        assertEquals("Saga", row.series)
        assertEquals(32, row.pageCount)
        assertEquals(source, row.sourceId)
        assertFalse(slice.holdsMore)
    }

    @Test
    fun `a Komga server with more series than the first read takes says so`() = runBlocking {
        answers["/api/v1/series"] = """{"content":[],"number":0,"last":false,"totalElements":400}"""

        val slice = KomgaContributor.slice(source, KomgaClient(KomgaAddress.from(base, "key")!!))

        assertTrue(slice.holdsMore)
    }

    @Test
    fun `an Audiobookshelf book is a library row with a server identity and no path`() = runBlocking {
        answers["/api/libraries"] =
            """{"libraries":[{"id":"lib_1","name":"Books","mediaType":"book"},{"id":"lib_2","name":"Shows","mediaType":"podcast"}]}"""
        answers["/api/libraries/lib_1/items"] =
            """{"results":[{"id":"li_1","media":{"metadata":{"title":"Wizards First Rule","authorName":"Terry Goodkind"},"duration":12000.9}}],"total":1}"""
        val account = AudiobookshelfAccount(base, "root", "tok")

        val slice = AudiobookshelfContributor.slice(source, account, AudiobookshelfClient())

        val row = slice.publications.single()
        assertEquals(source, row.identity.serverIdentifier?.sourceId)
        assertEquals("abs:li_1", row.identity.serverIdentifier?.remoteId)
        assertNull(row.identity.normalizedPath)
        assertEquals("Wizards First Rule", row.displayTitle)
        assertEquals(listOf("Terry Goodkind"), row.authors)
        assertTrue(row.format.isAudio)
        assertEquals(source, row.sourceId)
        assertFalse(slice.holdsMore)
    }
}
