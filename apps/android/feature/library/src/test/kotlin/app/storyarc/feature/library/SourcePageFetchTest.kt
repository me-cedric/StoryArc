package app.storyarc.feature.library

import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.format.PageStreamException
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * A page of an OPDS-PSE stream is fetched under the same rules as every streamed read, and its
 * response is untrusted input. iOS's `SourcePageFetchTests` asserts the same cases.
 */
class SourcePageFetchTest {

    private lateinit var server: HttpServer
    private var seenAuthorization: String? = null
    private var status = 200
    private var body = byteArrayOf(1, 2, 3)
    private var declaredLength: Long? = null

    private val page: String get() = "http://localhost:${server.address.port}/pse/1/0"

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            seenAuthorization = exchange.requestHeaders.getFirst("Authorization")
            exchange.sendResponseHeaders(status, declaredLength ?: body.size.toLong())
            // Flushed before the close, which throws when fewer bytes than declared were written:
            // the client has its headers by then, and that is all a declared length needs.
            runCatching { exchange.responseBody.use { out -> out.write(body); out.flush() } }
        }
        server.start()
    }

    @After
    fun stop() {
        server.stop(0)
    }

    private fun transport() = SourceRangeTransport(CertificatePins(), null) { emptyList() }

    @Test
    fun aPageComesBack() = runBlocking {
        assertArrayEquals(byteArrayOf(1, 2, 3), transport().page(page))
    }

    @Test
    fun anAddressWithNoConfiguredSourceCarriesNoCredential() = runBlocking {
        transport().page(page)
        assertNull(seenAuthorization)
    }

    @Test
    fun aNonWebAddressIsRefusedBeforeARequest() = runBlocking {
        try {
            transport().page("file:///etc/passwd")
            fail("a file address must be refused")
        } catch (_: SourceRangeTransportException.Unfetchable) {
        }
    }

    @Test
    fun aStatusThatIsNotASuccessIsRefused() = runBlocking {
        status = 404
        try {
            transport().page(page)
            fail("a 404 must be refused")
        } catch (refused: PageStreamException.Refused) {
            assertEquals(404, refused.status)
        }
    }

    @Test
    fun aRedirectIsRefusedNotFollowed() = runBlocking {
        status = 302
        try {
            transport().page(page)
            fail("a redirect must be refused")
        } catch (refused: PageStreamException.Refused) {
            assertEquals(302, refused.status)
        }
    }

    @Test
    fun aBodyOverTheLimitIsRefused() = runBlocking {
        body = ByteArray(10)
        try {
            transport().page(page, maxBytes = 4)
            fail("an oversize body must be refused")
        } catch (_: PageStreamException.TooLarge) {
        }
    }

    @Test
    fun aDeclaredLengthOverTheLimitIsRefusedBeforeTheBody() = runBlocking {
        declaredLength = 999_999
        try {
            transport().page(page, maxBytes = 4)
            fail("a declared length over the limit must be refused")
        } catch (_: PageStreamException.TooLarge) {
        }
    }
}
