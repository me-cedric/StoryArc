package app.storyarc.feature.library

import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.OpdsCredential
import app.storyarc.core.catalogue.WebDavAddress
import app.storyarc.core.catalogue.WebDavEntry
import app.storyarc.core.catalogue.WebDavError
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceConnectionState
import app.storyarc.core.model.SourceKind
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A WebDAV folder as a network share: told apart from SMB by its locator, walked like one,
 * and reported grey when it does not answer. iOS's `WebDavSourceTests` holds the same cases.
 */
class WebDavSourceTest {

    private lateinit var server: HttpServer
    private var status = 207
    private val asked = mutableListOf<String>()

    private val base: String get() = "http://localhost:${server.address.port}/dav"

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path.trimEnd('/')
            asked += path
            val body = when (path) {
                "/dav" -> multi("/dav/", folder("/dav/Batman/"), file("/dav/Notes.txt", 5), file("/dav/Issue 1.cbz", 1234))
                "/dav/Batman" -> multi("/dav/Batman/", file("/dav/Batman/Batman 002.cbz", 99))
                else -> ""
            }.toByteArray()
            exchange.sendResponseHeaders(if (path in listOf("/dav", "/dav/Batman")) status else 404, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
    }

    @After
    fun stop() {
        server.stop(0)
    }

    private fun source(locator: String) = Source(
        id = UUID.randomUUID(),
        displayName = "Comics",
        kind = SourceKind.NETWORK_SHARE,
        locator = locator,
    )

    @Test
    fun `an http locator is a WebDAV folder and never an SMB share`() {
        val dav = source(base)
        assertNotNull(WebDavPage.of(dav, null))
        assertNull(SmbPage.of(dav, null))
        val smb = source("smb://nas/comics")
        assertNull(WebDavPage.of(smb, null))
        assertNotNull(SmbPage.of(smb, null))
    }

    @Test
    fun `the secret is read the way the ranged reader reads it, so a stream is signed in`() {
        val signedIn = source("https://ann@nas.example.com/dav").copy(credentialReference = "ref")
        val page = WebDavPage.of(signedIn) { OpdsCredential.Basic("ann", "s3cret").stored }!!
        assertEquals("s3cret", page.address.password)
        assertEquals("ann", page.address.username)
        assertEquals(OpdsCredential.Basic("ann", "s3cret"), page.address.credential)
        // What `SourceRangeTransport` and the download queue do with the same secret.
        assertEquals(OpdsCredential.Basic("ann", "s3cret"), OpdsCredential.of(OpdsCredential.Basic("ann", "s3cret").stored))
        assertNull(WebDavPage.of(signedIn) { "not a credential" })
    }

    @Test
    fun `a folder whose password is gone has no page`() {
        assertNull(WebDavPage.of(source(base).copy(credentialReference = "missing"), null))
    }

    @Test
    fun `the walk files each publication under its own address and skips what is not one`() = runBlocking {
        val id = UUID.randomUUID()
        val page = WebDavPage.of(source(base), null)!!.walk(id, CertificatePins())
        assertEquals(
            setOf("$base/Issue%201.cbz", "$base/Batman/Batman%20002.cbz"),
            page.slice.publications.map { it.identity.normalizedPath }.toSet(),
        )
        assertTrue(page.slice.publications.all { it.sourceId == id })
        assertEquals(1234L, page.slice.publications.first { it.displayTitle == "Issue 1" }.fileSize)
        assertEquals(emptyList<String>(), page.queue)
        assertEquals(listOf("/dav", "/dav/Batman"), asked)
    }

    @Test
    fun `a probe of a folder that answers is connected`() = runBlocking {
        assertEquals(SourceConnectionState.Connected, probe(source(base)))
    }

    @Test
    fun `only a refused password asks the reader to act`() = runBlocking {
        status = 401
        // The listing path answers 404 for everything else, so force the root to refuse.
        server.removeContext("/")
        server.createContext("/") { it.sendResponseHeaders(401, -1); it.close() }
        assertEquals(SourceConnectionState.Unauthorized(REFUSED), probe(source(base)))
    }

    @Test
    fun `a server that does not answer is grey`() = runBlocking {
        val port = server.address.port
        server.stop(0)
        assertEquals(SourceConnectionState.Unreachable(NOW), probe(source("http://localhost:$port/dav")))
        assertEquals(
            SourceConnectionState.Unreachable(NOW),
            WebDavSourceState.of(WebDavError.NotFound, NOW, REFUSED),
        )
    }

    @Test
    fun `the browser draws folders first and only publications as files`() {
        val address = WebDavAddress.parse("https://nas.example.com/dav")!!
        val id = UUID.randomUUID()
        val entries = listOf(
            WebDavEntry("Issue 10.cbz", "/dav/Issue 10.cbz", false, 5),
            WebDavEntry("Notes.txt", "/dav/Notes.txt", false, 1),
            WebDavEntry("Batman", "/dav/Batman", true, 0),
            WebDavEntry("Issue 2.cbz", "/dav/Issue 2.cbz", false, 7),
        )
        val rows = WebDavBrowsing.rows(entries, id, address, "/dav")
        assertEquals(listOf("/dav/Batman", "/dav/Issue 2.cbz", "/dav/Issue 10.cbz"), rows.map { it.entry.path })
        val file = rows[1] as WebDavBrowsing.Row.File
        assertEquals("https://nas.example.com/dav/Issue%202.cbz", file.url)
        assertEquals(file.url, file.publication.identity.normalizedPath)
        assertEquals(id, file.publication.sourceId)
    }

    private suspend fun probe(source: Source) =
        SourceHealth.probe(source, null, CertificatePins(), NOW, REFUSED, "encryption")

    private fun multi(vararg parts: String) =
        """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">${parts.joinToString("")}</d:multistatus>"""

    private fun folder(href: String) =
        """<d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"""

    private fun file(href: String, length: Long) =
        """<d:response><d:href>${href.replace(" ", "%20")}</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>$length</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"""

    private companion object {
        const val NOW = 1_000L
        const val REFUSED = "password refused"
    }
}
