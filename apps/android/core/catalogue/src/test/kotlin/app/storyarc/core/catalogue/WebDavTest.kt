package app.storyarc.core.catalogue

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * `network-share`'s *WebDAV transport*: the address rules, the parse of an untrusted answer,
 * and the client against a real server on the loopback interface.
 *
 * iOS's `WebDavTests` asserts the same cases.
 */
class WebDavTest {

    private lateinit var server: HttpServer
    private var status = 207
    private var body = LISTING
    private var headers = mapOf("Content-Type" to "application/xml")
    private var chunked = false
    private var seenMethod: String? = null
    private var seenDepth: String? = null
    private var seenAuthorization: String? = null
    private var seenPath: String? = null
    private var requests = 0

    private val port: Int get() = server.address.port
    private val base: String get() = "http://localhost:$port/dav/comics"

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            requests++
            seenMethod = exchange.requestMethod
            seenDepth = exchange.requestHeaders.getFirst("Depth")
            seenAuthorization = exchange.requestHeaders.getFirst("Authorization")
            seenPath = exchange.requestURI.rawPath
            headers.forEach { (name, value) -> exchange.responseHeaders.add(name, value) }
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, if (chunked) 0L else bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun stop() {
        server.stop(0)
    }

    // The address.

    @Test
    fun aMissingSchemeIsCompletedToHttpsAndNeverToHttp() {
        assertEquals("https://nas.example.com/dav", WebDavAddress.parse("nas.example.com/dav/")?.url)
        assertEquals("http://nas.local:8080/dav", WebDavAddress.parse("http://nas.local:8080/dav")?.url)
    }

    @Test
    fun anAddressThatIsNotAFolderIsRefused() {
        assertNull(WebDavAddress.parse(""))
        assertNull(WebDavAddress.parse("smb://nas/share"))
        assertNull(WebDavAddress.parse("https://nas/dav?x=1"))
        assertNull(WebDavAddress.parse("https://nas/my dav"))
    }

    @Test
    fun theLocatorKeepsTheUserNameAndNeverThePassword() {
        val address = WebDavAddress.parse("https://nas.example.com/remote.php/dav/files/ann", "ann", "s3cret")!!
        assertEquals("https://ann@nas.example.com/remote.php/dav/files/ann", address.locator)
        assertFalse(address.locator.contains("s3cret"))
        val back = WebDavAddress.fromLocator(address.locator, "s3cret")!!
        assertEquals("ann", back.username)
        assertEquals("s3cret", back.password)
        assertEquals(address.url, back.url)
        assertNull(WebDavAddress.fromLocator("smb://nas/share", null))
    }

    @Test
    fun basicTravelsOverHttpsAndOverHttpOnlyOnTheLocalNetwork() {
        fun refused(url: String, user: String? = "ann") = WebDavAddress.parse(url, user, "pw")!!.refusesClearTextCredentials
        assertFalse(refused("https://nas.example.com/dav"))
        assertFalse(refused("http://nas.local/dav"))
        assertFalse(refused("http://nas/dav"))
        assertFalse(refused("http://192.168.1.20:8080/dav"))
        assertFalse(refused("http://10.0.0.5/dav"))
        assertFalse(refused("http://172.20.1.1/dav"))
        assertFalse(refused("http://localhost:4450/dav"))
        assertTrue(refused("http://nas.example.com/dav"))
        assertTrue(refused("http://8.8.8.8/dav"))
        assertTrue(refused("http://172.32.1.1/dav"))
        assertFalse("a guest is never refused", refused("http://nas.example.com/dav", user = null))
    }

    // The parse.

    private fun parse(xml: String, folder: String = "/dav/comics") =
        WebDavListing.parse(xml.toByteArray(), folder, OpdsOrigin.of("http://nas/")!!)

    @Test
    fun aListingGivesFoldersAndFilesWithoutTheFolderItself() {
        val entries = parse(LISTING)
        assertEquals(listOf("Batman", "Issue 1.cbz"), entries.map { it.name })
        assertTrue(entries[0].isDirectory)
        assertEquals("/dav/comics/Batman", entries[0].path)
        assertEquals(1234L, entries[1].length)
        assertEquals("/dav/comics/Issue 1.cbz", entries[1].path)
    }

    @Test
    fun aPropertyTheServerCouldNotGiveIsIgnored() {
        val xml = response("/dav/comics/a.cbz", "<d:getcontentlength>99</d:getcontentlength>", "HTTP/1.1 404 Not Found")
        assertEquals(0L, parse(wrap(xml)).single().length)
    }

    @Test
    fun aDocumentTypeIsRefused() {
        val xml = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY a "aaaa"><!ENTITY b "&a;&a;&a;&a;">]>""" + LISTING.substringAfter("?>")
        assertTrue(runCatching { parse(xml) }.exceptionOrNull() === WebDavError.Hostile)
    }

    @Test
    fun anExternalEntityIsRefusedAndReadsNothing() {
        val xml = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><d:multistatus xmlns:d="DAV:">&e;</d:multistatus>"""
        assertTrue(runCatching { parse(xml) }.exceptionOrNull() === WebDavError.Hostile)
    }

    @Test
    fun moreThanTheEntryCapIsRefused() {
        val many = (0..WebDavListing.MAX_ENTRIES).joinToString("") { response("/dav/comics/f$it.cbz", "") }
        assertTrue(runCatching { parse(wrap(many)) }.exceptionOrNull() === WebDavError.Hostile)
    }

    @Test
    fun anElementNestedTooDeepIsRefused() {
        val deep = "<a>".repeat(WebDavListing.MAX_DEPTH + 1) + "</a>".repeat(WebDavListing.MAX_DEPTH + 1)
        assertTrue(runCatching { parse("""<d:multistatus xmlns:d="DAV:">$deep</d:multistatus>""") }.exceptionOrNull() === WebDavError.Hostile)
    }

    @Test
    fun anHrefOutsideTheFolderOrOnAnotherHostIsDropped() {
        val xml = wrap(
            response("/dav/comics", "") +
                response("/etc/passwd", "") +
                response("/dav/comics/../secret", "") +
                response("/dav/comics/Batman/deep.cbz", "") +
                response("http://elsewhere.example/dav/comics/x.cbz", "") +
                response("http://nas/dav/comics/ok%20name.cbz", ""),
        )
        assertEquals(listOf("ok name.cbz"), parse(xml).map { it.name })
    }

    @Test
    fun brokenXmlIsRefusedNotCrashed() {
        assertTrue(runCatching { parse("<d:multistatus") }.exceptionOrNull() === WebDavError.Hostile)
    }

    // The client.

    @Test
    fun aFolderIsListedWithOnePropfindOfDepthOne() = runBlocking {
        val entries = WebDavClient(WebDavAddress.parse(base)!!).list()
        assertEquals(listOf("Batman", "Issue 1.cbz"), entries.map { it.name })
        assertEquals("PROPFIND", seenMethod)
        assertEquals("1", seenDepth)
        assertEquals("/dav/comics", seenPath)
        assertNull(seenAuthorization)
    }

    @Test
    fun aChunkedAnswerIsRead() = runBlocking {
        chunked = true
        assertEquals(2, WebDavClient(WebDavAddress.parse(base)!!).list().size)
    }

    @Test
    fun theCredentialIsSentAsBasic() = runBlocking {
        WebDavClient(WebDavAddress.parse(base, "ann", "pw")!!).list()
        assertEquals("Basic " + java.util.Base64.getEncoder().encodeToString("ann:pw".toByteArray()), seenAuthorization)
    }

    @Test
    fun aFolderNameWithASpaceIsAskedForEncoded() = runBlocking {
        WebDavClient(WebDavAddress.parse(base)!!).list("/dav/comics/Dr Strange")
        assertEquals("/dav/comics/Dr%20Strange", seenPath)
    }

    @Test
    fun aRejectedPasswordIsUnauthorized() = runBlocking {
        status = 401
        assertEquals(WebDavError.Unauthorized, failure { WebDavClient(WebDavAddress.parse(base, "a", "b")!!).list() })
        status = 403
        assertEquals(WebDavError.Unauthorized, failure { WebDavClient(WebDavAddress.parse(base)!!).list() })
    }

    @Test
    fun aMissingFolderIsNotFound() = runBlocking {
        status = 404
        assertEquals(WebDavError.NotFound, failure { WebDavClient(WebDavAddress.parse(base)!!).list() })
    }

    @Test
    fun anAnswerThatIsNotMultiStatusIsNotWebDav() = runBlocking {
        status = 200
        body = "<html>hello</html>"
        assertEquals(WebDavError.NotWebDav(200), failure { WebDavClient(WebDavAddress.parse(base)!!).list() })
    }

    @Test
    fun aRedirectOnTheSameOriginIsFollowedAndAnotherOriginIsNot() = runBlocking {
        server.removeContext("/")
        server.createContext("/") { exchange ->
            val moved = exchange.requestURI.rawPath == "/dav/comics"
            if (moved) exchange.responseHeaders.add("Location", "/dav/comics/")
            val bytes = if (moved) ByteArray(0) else LISTING.toByteArray()
            exchange.sendResponseHeaders(if (moved) 301 else 207, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        assertEquals(2, WebDavClient(WebDavAddress.parse(base)!!).list().size)

        server.removeContext("/")
        server.createContext("/") { exchange ->
            exchange.responseHeaders.add("Location", "http://elsewhere.example/dav/")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        assertEquals(WebDavError.NotWebDav(302), failure { WebDavClient(WebDavAddress.parse(base)!!).list() })
    }

    @Test
    fun aRedirectToAnAddressThatIsNotAUriIsNotWebDavAndNeverACrash() = runBlocking {
        for (location in listOf("/dav/my comics/", "/dav/{comics}/")) {
            server.removeContext("/")
            server.createContext("/") { exchange ->
                exchange.responseHeaders.add("Location", location)
                exchange.sendResponseHeaders(301, -1)
                exchange.close()
            }
            assertEquals(WebDavError.NotWebDav(301), failure { WebDavClient(WebDavAddress.parse(base)!!).list() })
        }
    }

    @Test
    fun anAnswerOverTheSizeCapIsRefused() = runBlocking {
        body = " ".repeat(5 * 1024 * 1024)
        assertEquals(WebDavError.Hostile, failure { WebDavClient(WebDavAddress.parse(base)!!).list() })
    }

    @Test
    fun credentialsToAnOpenHostAreRefusedBeforeAnythingIsSent() = runBlocking {
        val address = WebDavAddress.parse("http://nas.example.com:$port/dav", "ann", "pw")!!
        assertEquals(WebDavError.ClearTextCredentials, failure { WebDavClient(address).list() })
        assertEquals(0, requests)
    }

    @Test
    fun noAnswerIsUnreachableAndNotAnError() = runBlocking {
        val dead = server.address.port
        server.stop(0)
        assertEquals(WebDavError.Unreachable, failure { WebDavClient(WebDavAddress.parse("http://localhost:$dead/dav")!!).list() })
        assertNotNull(dead)
    }

    @Test
    fun aCertificateNamesItsHost() {
        assertTrue(certificate.names("storyarc-test.invalid"))
        assertFalse(certificate.names("other.example"))
    }

    private val certificate = java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(
        java.io.ByteArrayInputStream(
            """
            -----BEGIN CERTIFICATE-----
            MIICvDCCAaQCCQCFu1YvS2eBAzANBgkqhkiG9w0BAQsFADAgMR4wHAYDVQQDDBVz
            dG9yeWFyYy10ZXN0LmludmFsaWQwHhcNMjYwOTA2MTUxNjQzWhcNNDYwOTAxMTUx
            NjQzWjAgMR4wHAYDVQQDDBVzdG9yeWFyYy10ZXN0LmludmFsaWQwggEiMA0GCSqG
            SIb3DQEBAQUAA4IBDwAwggEKAoIBAQCzbuveCoU6GRNNt5B6it0HDmfJcNjHvt3Z
            DyxvvadztCwEKPDb1eSflgr+lv0fPiPUXrq9XnmftjwOLjPsKxxYMgaeSBoSraB5
            7sz3xrYekXV6C5STeGHbFdgB47Bikds0sq34Ac+a9V8SW6D59DWx3CA+SLc5QFmM
            vU0gkswL0W8U1p/5sYirQNF3v2mFb/xjRKGGIkaB6dfH9XXewJdKIl8x4PkYlYES
            CXo/fkroHj2p0eTxrTf9CTCV0glqmdMJb98dFZ40jWQ2ALQGzBfLHl14lIMZDFHU
            ZDDinnEHeTrYwM7l0uo976AFWXkVsIUwXWfciYrnvKWnIfBexklLAgMBAAEwDQYJ
            KoZIhvcNAQELBQADggEBAJhDPhlht0JpnoprzeXIN8PqK2KlF6z6Ij8LQ+oAHBok
            3pjfzzhbk3IdQCU2YypXRuOSGtCoemCmf4ch83YUOyw5G4UxqV0ZDntNjEoq15uX
            Tw+mcpTuSVUfr+RutjLV71gLsHMX1SVffcMbF7YsUaUXS4oyGuXoRacibLGnMNm/
            PDiBzXAz1h69RmHytSB4Ws9Y93ofZpLeEP2KsFj8LRWLIiCXXWvloa2DnIUtWlB3
            47U3aVWUjIwaDa8Mup58ulyLR6lXipLlUSc9oepxWeoSDT46At3sWVzHjW1oxUd1
            ZDo1duNUATwIjAtwJuYlDK+BG/rO0X0JPc/0d5BAGLM=
            -----END CERTIFICATE-----
            """.trimIndent().toByteArray(),
        ),
    ) as java.security.cert.X509Certificate

    private suspend fun failure(block: suspend () -> Unit): Throwable? = runCatching { block() }.exceptionOrNull()

    private fun response(href: String, props: String, status: String = "HTTP/1.1 200 OK") =
        """<d:response><d:href>$href</d:href><d:propstat><d:prop>$props</d:prop><d:status>$status</d:status></d:propstat></d:response>"""

    private fun wrap(inner: String) = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">$inner</d:multistatus>"""

    private companion object {
        val LISTING = """<?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
            <d:response><d:href>/dav/comics/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
            <d:response><d:href>/dav/comics/Batman/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
            <d:response><d:href>/dav/comics/Issue%201.cbz</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>1234</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
            </d:multistatus>"""
    }
}
