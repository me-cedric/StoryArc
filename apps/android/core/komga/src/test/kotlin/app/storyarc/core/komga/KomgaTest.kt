package app.storyarc.core.komga

import app.storyarc.core.catalogue.RawHttp
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The address rules and the client against a real server on the loopback interface. iOS's `KomgaClientTests` asserts the same. */
class KomgaTest {
    private lateinit var server: HttpServer
    private lateinit var elsewhere: HttpServer
    private var status = 200
    private var reply = "{}"
    private var location: String? = null
    private var seen = mutableListOf<String>()
    private var seenMethod: String? = null
    private var seenBody: String? = null
    private var seenKey: String? = null
    private var seenAuthorization: String? = null
    private var elsewhereHits = 0

    private val port get() = server.address.port
    private fun client(secret: String = "key", user: String? = null, http: RawHttp = RawHttp()) =
        KomgaClient(KomgaAddress.from("http://localhost:$port", secret, user)!!, http = http)

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            seen += exchange.requestURI.rawPath + (exchange.requestURI.rawQuery?.let { "?$it" } ?: "")
            seenMethod = exchange.requestMethod
            seenBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            seenKey = exchange.requestHeaders.getFirst("X-API-Key")
            seenAuthorization = exchange.requestHeaders.getFirst("Authorization")
            location?.let { exchange.responseHeaders.add("Location", it) }
            val bytes = reply.toByteArray()
            exchange.sendResponseHeaders(status, if (status == 204) -1 else bytes.size.toLong())
            if (status != 204) exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        elsewhere = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        elsewhere.createContext("/") { exchange ->
            elsewhereHits++
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        elsewhere.start()
    }

    @After
    fun stop() {
        server.stop(0)
        elsewhere.stop(0)
    }

    // The address.

    @Test
    fun aTypedBaseIsTidiedAndAnUnusableOneIsRefused() {
        for (typed in listOf("https://k.example", "https://k.example/", "https://k.example/api", "k.example")) {
            assertEquals(typed, "https://k.example", KomgaAddress.from(typed, "key")!!.base)
        }
        assertEquals("http://nas.local:25600/komga", KomgaAddress.from("http://nas.local:25600/komga/", "key")!!.base)
        assertNull(KomgaAddress.from("ftp://k.example", "key"))
        assertNull(KomgaAddress.from("file:///etc/passwd", "key"))
        assertNull(KomgaAddress.from("https://k.example", "  "))
        assertNull(KomgaAddress.from("https://k.example", "ke\ny"))
        assertNull(KomgaAddress.from("https://k.example", "key", "an\rn"))
        assertNull(KomgaAddress.from("https://k.example\u0001", "key"))
        assertNull(KomgaAddress.from("https://k.example/?x=1", "key"))
        assertNull(KomgaAddress.from("https://k. example", "key"))
    }

    @Test
    fun theCredentialIsAnApiKeyOrBasic() {
        assertEquals("X-API-Key" to "key", KomgaAddress.from("https://k.example", "key")!!.credentialHeader)
        // "ann:pw" in Base64.
        assertEquals("Authorization" to "Basic YW5uOnB3", KomgaAddress.from("https://k.example", "pw", "ann")!!.credentialHeader)
    }

    @Test
    fun theStoredSecretReadsBackAsTheSameAddress() {
        for (user in listOf(null, "ann")) {
            val address = KomgaAddress.from("https://k.example", "p\nw", user)!!
            assertEquals(address, KomgaAddress.fromStored("https://k.example", address.stored))
        }
        assertEquals("header\nX-API-Key\nkey", KomgaAddress.from("https://k.example", "key")!!.stored)
        assertEquals("basic\nann\npw", KomgaAddress.from("https://k.example", "pw", "ann")!!.stored)
        assertNull(KomgaAddress.fromStored("https://k.example", "bearer\nsomething"))
        assertNull(KomgaAddress.fromStored("https://k.example", "header\nOther\nkey"))
    }

    @Test
    fun clearTextToAPublicHostIsRefusedAndTheLocalNetworkIsNot() {
        fun refused(base: String) = KomgaAddress.from(base, "key")!!.refusesClearTextCredentials
        assertTrue(refused("http://komga.example.com"))
        assertTrue(refused("http://8.8.8.8:25600"))
        assertFalse(refused("https://komga.example.com"))
        assertFalse(refused("http://192.168.1.5:25600"))
        assertFalse(refused("http://nas.local"))
        assertFalse(refused("http://localhost:25600"))
    }

    @Test
    fun anAddressNeverSaysWhatTheSecretIs() {
        val text = KomgaAddress.from("https://k.example", "s3cret-value", "ann")!!.toString()
        assertFalse(text, "s3cret-value" in text)
        assertTrue(text, "redacted" in text)
    }

    @Test
    fun anIdCannotClimbOutOfItsRoute() {
        assertEquals("http://h/api/v1/books/..%2Fx%20y/file", KomgaAddress("http://h", "k").fileUrl("../x y"))
    }

    @Test
    fun anIdThatNamesADirectoryIsRefused() {
        for (id in listOf("", ".", "..")) {
            assertThrows(KomgaError.BadAddress::class.java) { KomgaAddress.segment(id) }
        }
    }

    // The client.

    @Test
    fun connectingAsksWhoTheKeyBelongsToAndSendsTheHeader() = runBlocking {
        reply = """{"id":"u1","email":"ada@example.com","roles":["USER"]}"""
        assertEquals("ada@example.com", client().connect().username)
        assertEquals(listOf("/api/v2/users/me"), seen)
        assertEquals("GET", seenMethod)
        assertEquals("key", seenKey)
        assertNull(seenAuthorization)
    }

    @Test
    fun aPasswordGoesAsBasic() = runBlocking {
        reply = """{"email":"ann@example.com"}"""
        client("pw", "ann").connect()
        assertEquals("Basic YW5uOnB3", seenAuthorization)
        assertNull(seenKey)
    }

    @Test
    fun librariesAndSeriesDecodeAndIgnoreWhatTheyDoNotKnow() = runBlocking {
        reply = """[{"id":"L1","name":"Comics","root":"/data","unavailable":false,"newField":1},{"id":"L2","name":"Gone","unavailable":true}]"""
        val libraries = client().libraries()
        assertEquals(listOf("Comics", "Gone"), libraries.map { it.name })
        assertTrue(libraries[1].unavailable)

        reply = """{"content":[{"id":"S1","libraryId":"L1","name":"saga","booksCount":3,"booksReadCount":1,
            "metadata":{"title":"Saga","status":"ONGOING","genres":["Sci-Fi"],"ageRating":null}}],
            "number":0,"last":false,"totalElements":120}"""
        val page = client().series("L1", page = 2)
        assertEquals("Saga", page.content.single().title)
        assertEquals(listOf("Sci-Fi"), page.content.single().metadata.genres)
        assertTrue(page.hasMore)
        assertEquals(
            "/api/v1/series?library_id=L1&page=2&size=50&sort=metadata.titleSort",
            seen.last(),
        )
    }

    @Test
    fun aSeriesWithNoCuratedTitleShowsItsName() {
        assertEquals("saga", KomgaSeries(id = "S1", name = "saga").title)
    }

    @Test
    fun booksCarryProgressAndMediaState() = runBlocking {
        reply = """{"content":[{"id":"B1","seriesId":"S1","name":"Saga 01","number":1,"sizeBytes":1000,
            "media":{"status":"READY","mediaType":"application/vnd.comicbook+zip","pagesCount":30},
            "metadata":{"title":"","number":"1","numberSort":1.0,"authors":[{"name":"Ann","role":"writer"}]},
            "readProgress":{"page":12,"completed":false,"readDate":"2026-01-01T00:00:00Z"}},
            {"id":"B2","media":{"status":"ERROR"}}],"last":true}"""
        val books = client().books("S1").content
        assertEquals("Saga 01", books[0].title)
        assertEquals(12, books[0].readProgress?.page)
        assertTrue(books[0].isServable)
        assertFalse(books[1].isServable)
        assertNull(books[1].readProgress)
        assertEquals("/api/v1/series/S1/books?page=0&size=50&sort=metadata.numberSort", seen.last())
    }

    @Test
    fun readListsAndCollectionsAreListedAndPaged() = runBlocking {
        reply = """{"content":[{"id":"R1","name":"Event","bookIds":["B1","B2"]}],"last":true}"""
        assertEquals(listOf("B1", "B2"), client().readLists().content.single().bookIds)
        assertEquals("/api/v1/readlists?page=0&size=50", seen.last())
        client().readListBooks("R1", 1)
        assertEquals("/api/v1/readlists/R1/books?page=1&size=50", seen.last())
        reply = """{"content":[{"id":"C1","name":"Favourites","seriesIds":["S1"]}],"last":true}"""
        assertEquals("Favourites", client().collections().content.single().name)
        client().collectionSeries("C1")
        assertEquals("/api/v1/collections/C1/series?page=0&size=50", seen.last())
    }

    @Test
    fun coversComeThroughTheClientWithTheHeader() = runBlocking {
        reply = "PNG"
        assertEquals("PNG", String(client().seriesCover("S1")))
        assertEquals("/api/v1/series/S1/thumbnail", seen.last())
        assertEquals("key", seenKey)
        client().bookCover("B1")
        client().readListCover("R1")
        client().collectionCover("C1")
        assertEquals(
            listOf(
                "/api/v1/series/S1/thumbnail", "/api/v1/books/B1/thumbnail",
                "/api/v1/readlists/R1/thumbnail", "/api/v1/collections/C1/thumbnail",
            ),
            seen,
        )
    }

    @Test
    fun progressIsPatchedWithPageAndCompletedAndUnreadIsDeleted() = runBlocking {
        status = 204
        client().setProgress("B1", 12, completed = false)
        assertEquals("PATCH", seenMethod)
        assertEquals("/api/v1/books/B1/read-progress", seen.last())
        assertEquals("""{"page":12,"completed":false}""", seenBody)
        client().setProgress("B1", 30, completed = true)
        assertEquals("""{"page":30,"completed":true}""", seenBody)
        client().markRead("B1")
        assertEquals("""{"completed":true}""", seenBody)
        client().markUnread("B1")
        assertEquals("DELETE", seenMethod)
        assertEquals("", seenBody)
    }

    @Test
    fun theDownloadQueueGetsTheHeaderAndAnAddressWithoutASecret() {
        val address = KomgaAddress.from("https://k.example", "key")!!
        assertEquals("X-API-Key" to "key", KomgaClient(address).authorization())
        assertFalse("key" in address.fileUrl("B1"))
    }

    // What goes wrong.

    @Test
    fun aRejectedSecretIsUnauthorized() {
        for (code in listOf(401, 403)) {
            status = code
            assertThrows(KomgaError.Unauthorized::class.java) { runBlocking { client().libraries() } }
        }
    }

    @Test
    fun aMissingRouteAndAServerErrorAreNamedApart() {
        status = 404
        assertEquals("v1/readlists", assertThrows(KomgaError.RouteMissing::class.java) { runBlocking { client().readLists() } }.path)
        status = 500
        assertEquals(500, assertThrows(KomgaError.Http::class.java) { runBlocking { client().libraries() } }.status)
    }

    @Test
    fun aRedirectIsNotFollowedSoTheCredentialStaysHome() {
        status = 302
        location = "http://localhost:${elsewhere.address.port}/steal"
        assertEquals(302, assertThrows(KomgaError.Http::class.java) { runBlocking { client().libraries() } }.status)
        assertEquals(0, elsewhereHits)
    }

    @Test
    fun anAnswerThatIsNotJsonOrIsTooBigIsUnexpectedNotACrash() {
        reply = "<html>login</html>"
        assertThrows(KomgaError.UnexpectedResponse::class.java) { runBlocking { client().libraries() } }
        reply = "x".repeat(100)
        val small = RawHttp(maxBodyBytes = 10)
        assertThrows(KomgaError.UnexpectedResponse::class.java) { runBlocking { client(http = small).libraries() } }
    }

    @Test
    fun noAnswerIsUnreachable() {
        val dead = client()
        server.stop(0)
        assertThrows(KomgaError.Unreachable::class.java) { runBlocking { dead.libraries() } }
    }

    @Test
    fun clearTextToAPublicHostSendsNothing() {
        val address = KomgaAddress.from("http://komga.example.com", "key")!!
        assertThrows(KomgaError.ClearTextCredentials::class.java) { runBlocking { KomgaClient(address).libraries() } }
        assertTrue(seen.isEmpty())
        assertNotNull(address)
    }
}
