package app.storyarc.feature.library

import app.storyarc.core.kavita.KavitaAddress
import app.storyarc.core.kavita.KavitaClient
import app.storyarc.core.model.MetadataOrigin
import app.storyarc.core.model.Publication
import app.storyarc.core.model.PublicationFormat
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceKind
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A server's shelf grows while its read runs, ten series at a time (task 2.5).
 *
 * The reader sees rows after the first ten series, not after the sixtieth.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SliceAdoptionTest {

    /** A server with [count] series of one chapter each, newest first. */
    private fun server(count: Int): HttpServer {
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val query = exchange.requestURI.query.orEmpty()
            val (code, body) = when {
                path.endsWith("/Plugin/authenticate") -> 200 to """{"username":"ada","token":"t"}"""
                path.endsWith("/Series/recently-added-v2") ->
                    200 to (1..count).joinToString(",", "[", "]") { """{"id":$it,"name":"S$it","libraryId":7}""" }
                path.endsWith("/Series/volumes") -> {
                    val id = Regex("seriesId=(\\d+)").find(query)?.groupValues?.get(1) ?: "0"
                    200 to """[{"id":$id,"number":1,"chapters":[{"id":$id,"number":"1","pages":22}]}]"""
                }
                else -> 404 to ""
            }
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        return server
    }

    @Test
    fun `the shelf is told after every ten series, before the read ends`() {
        val server = server(25)
        try {
            val client = KavitaClient(KavitaAddress("http://localhost:${server.address.port}", "key"))
            val told = mutableListOf<Triple<Int, Int, Int>>()
            var returned = false
            val page = runBlocking {
                KavitaContributor.page(UUID.randomUUID(), client, 1) { rows, done, total ->
                    assertTrue("told before the page returned", !returned)
                    told += Triple(rows.size, done, total)
                }.also { returned = true }
            }

            assertEquals(listOf(Triple(10, 10, 25), Triple(10, 20, 25), Triple(5, 25, 25)), told)
            assertEquals(25, page.slice.publications.size)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `the view model adopts each slice and the read reports it`() {
        val root = File(System.getProperty("storyarc.library.projectDir"), "src/main/kotlin/app/storyarc/feature/library")
        val model = File(root, "LibraryViewModel.kt").readText()
        val library = File(root, "ServerLibrary.kt").readText()

        assertTrue(model.contains("onSlice = { adoptSlice(it) }"))
        assertTrue(library.contains("ActivityProgress.Count(done, total)"))
    }

    @Test
    fun `the shelf order is its sort, not the order the slices arrived in`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val source = UUID.randomUUID()
        val library = LibraryViewModel(app)
        library.addSource(Source(id = source, displayName = "Attic", kind = SourceKind.KAVITA_SERVER))
        fun row(title: String) = Publication(
            identity = PublicationIdentity(
                serverIdentifier = PublicationIdentity.ServerIdentifier(sourceId = source, remoteId = "chapter:$title"),
            ),
            format = PublicationFormat.CBZ,
            displayTitle = title,
            origin = MetadataOrigin.AUTHORITATIVE,
            sourceId = source,
        )

        library.adoptSlice(listOf(row("Zephyr") to source, row("Mango") to source))
        assertEquals(2, library.visible.value.size)
        library.adoptSlice(listOf(row("Atlas") to source))

        assertEquals(listOf("Atlas", "Mango", "Zephyr"), library.visible.value.map { it.displayTitle })
    }
}
