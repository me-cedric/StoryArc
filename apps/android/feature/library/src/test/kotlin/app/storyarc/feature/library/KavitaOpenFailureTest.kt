package app.storyarc.feature.library

import android.content.Context
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.storyarc.core.designsystem.theme.StoryArcTheme
import app.storyarc.core.kavita.KavitaAddress
import app.storyarc.core.model.Download
import app.storyarc.core.model.DownloadLibrary
import app.storyarc.core.model.Publication
import app.storyarc.core.persistence.DownloadStore
import app.storyarc.core.persistence.KavitaOrigin
import app.storyarc.core.persistence.KavitaProgressStore
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A reading-list entry that does not open says which entry, and why.
 *
 * The field report: a comic opened from a Kavita reading list "showed a loader for ever". A
 * failed open cleared the row's spinner and said nothing else. These tests tap a real row of
 * [KavitaListScreen] against a local server and read the snackbar the tap leaves.
 *
 * `GraphicsMode.NATIVE` and `sdk = [34]` for the reasons [KavitaCardFactsTest] gives.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class KavitaOpenFailureTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var server: HttpServer? = null

    /** One entry, in the shape `ReadingList/items` answers. */
    private val items = """
        [{"id":1,"order":0,"chapterId":3103,"seriesId":312,"seriesName":"Lantern Green",
          "pagesRead":0,"pagesTotal":22,"volumeId":516,"libraryId":2,"title":"Issue #43"}]
    """.trimIndent()

    /** The committed fixture corpus, from this module's own directory rather than a walk. */
    private val corpus: File = File(
        requireNotNull(System.getProperty("storyarc.library.projectDir")) {
            "storyarc.library.projectDir is not set — see this module's build.gradle.kts"
        },
    ).resolve("../../../..").canonicalFile.resolve("packages/test-fixtures")

    /** A server that lists [items] itself, and answers the chapter download with [chapter]. */
    private fun serve(
        items: String = this.items,
        listStatus: Int = 200,
        chapter: (com.sun.net.httpserver.HttpExchange) -> Unit,
    ): Int {
        val started = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        started.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            if (path.endsWith("/Download/chapter")) return@createContext chapter(exchange)
            if (path.endsWith("/ReadingList/items") && listStatus != 200) {
                exchange.sendResponseHeaders(listStatus, -1)
                return@createContext exchange.close()
            }
            val body = when {
                path.endsWith("/Plugin/authenticate") -> """{"username":"ada","token":"t"}"""
                path.endsWith("/ReadingList/items") -> items
                else -> null
            }?.toByteArray()
            exchange.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
            exchange.responseBody.use { stream -> body?.let(stream::write) }
        }
        started.start()
        server = started
        return started.address.port
    }

    @After
    fun stop() {
        server?.stop(0)
    }

    private fun tapTheEntry(
        port: Int,
        title: String = "Issue #43",
        sourceId: String = "kavita-open",
        onOpen: (Publication, String) -> Unit = { _, _ -> },
    ) {
        val page = KavitaPage(sourceId, "Attic", KavitaAddress("http://localhost:$port", "key"))
        compose.setContent {
            StoryArcTheme {
                KavitaListScreen(server = page, listId = 8, title = "Crossover", onOpen = onOpen, onBack = {})
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty()
        }
        // The title itself, where a reader taps: the row centre can fall on a row button.
        compose.onNodeWithText(title, useUnmergedTree = true).performClick()
    }

    private fun waitForSnackbar(expected: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(expected)).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(compose.onAllNodes(hasText(expected)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `a download the server fails names the entry and the server`() {
        tapTheEntry(serve { exchange -> exchange.sendResponseHeaders(500, -1); exchange.close() })

        waitForSnackbar(
            context.getString(R.string.kavita_open_failed, "Issue #43") + " " +
                context.getString(R.string.kavita_open_unreachable, "Attic"),
        )
    }

    @Test
    fun `a list the server fails to send says so instead of showing an empty list`() {
        val port = serve(listStatus = 500) { exchange -> exchange.sendResponseHeaders(500, -1); exchange.close() }
        val page = KavitaPage("kavita-list", "Attic", KavitaAddress("http://localhost:$port", "key"))
        compose.setContent {
            StoryArcTheme {
                KavitaListScreen(server = page, listId = 8, title = "Crossover", onOpen = { _, _ -> }, onBack = {})
            }
        }

        waitForSnackbar(
            context.getString(R.string.kavita_list_failed, "Crossover") + " " +
                context.getString(R.string.kavita_open_unreachable, "Attic"),
        )
    }

    @Test
    fun `a file the reader cannot read says so rather than blaming the server`() {
        tapTheEntry(
            serve { exchange ->
                val bytes = "not a comic".toByteArray()
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            },
        )

        waitForSnackbar(
            context.getString(R.string.kavita_open_failed, "Issue #43") + " " +
                context.getString(R.string.kavita_open_unreadable, "Attic"),
        )
    }

    @Test
    fun `an opened entry remembers its origin and its server identity`() {
        // Its own chapter id, distinct from `items` above: the cache path a download is
        // written to is named from it, and this is the one test in the suite that writes a
        // real, indexable comic there.
        val entryItems = """
            [{"id":2,"order":0,"chapterId":9002,"seriesId":312,"seriesName":"Marsh Auburn",
              "pagesRead":0,"pagesTotal":1,"volumeId":55,"libraryId":7,"title":"Issue #1"}]
        """.trimIndent()
        val comic = corpus.resolve("comics/single-page.cbz").readBytes()
        var opened: Publication? = null
        val sourceId = java.util.UUID.randomUUID().toString()

        tapTheEntry(
            serve(items = entryItems) { exchange ->
                exchange.sendResponseHeaders(200, comic.size.toLong())
                exchange.responseBody.use { it.write(comic) }
            },
            title = "Issue #1",
            sourceId = sourceId,
            onOpen = { publication, _ -> opened = publication },
        )

        compose.waitUntil(10_000) { opened != null }
        val publication = requireNotNull(opened)
        assertEquals("chapter:9002", publication.identity.serverIdentifier?.remoteId)
        val origin = KavitaProgressStore.open(context).origin(publication.id)
        assertEquals(sourceId, origin?.sourceId)
        assertEquals(7, origin?.libraryId)
        assertEquals(312, origin?.seriesId)
        assertEquals(55, origin?.volumeId)
        assertEquals(9002, origin?.chapterId)
    }

    @Test
    fun `a chapter already on this device opens without asking the server again`() {
        val entryItems = """
            [{"id":3,"order":0,"chapterId":9003,"seriesId":312,"seriesName":"Marsh Auburn",
              "pagesRead":0,"pagesTotal":1,"volumeId":55,"libraryId":7,"title":"Issue #2"}]
        """.trimIndent()
        val comic = corpus.resolve("comics/single-page.cbz").readBytes()
        File(context.cacheDir, "kavita").apply { mkdirs() }.resolve("chapter-9003.cbz").writeBytes(comic)
        var downloads = 0
        var opened: Publication? = null

        tapTheEntry(
            serve(items = entryItems) { exchange ->
                downloads++
                exchange.sendResponseHeaders(500, -1)
                exchange.close()
            },
            title = "Issue #2",
            sourceId = java.util.UUID.randomUUID().toString(),
            onOpen = { publication, _ -> opened = publication },
        )

        compose.waitUntil(10_000) { opened != null }
        assertEquals(0, downloads)
    }

    @Test
    fun `a chapter kept offline opens from the kept file and the server is not asked`() {
        val entryItems = """
            [{"id":4,"order":0,"chapterId":9004,"seriesId":312,"seriesName":"Marsh Auburn",
              "pagesRead":0,"pagesTotal":1,"volumeId":55,"libraryId":7,"title":"Issue #3"}]
        """.trimIndent()
        val comic = corpus.resolve("comics/single-page.cbz").readBytes()
        // Kept the way the queue keeps one: a finished record, its file, and an origin.
        val downloads = DownloadStore.open(context)
        val kept = Download(
            id = "kept-9004", title = "Issue #3", remote = "x", mediaType = "application/vnd.comicbook+zip",
            state = Download.State.Finished,
        )
        downloads.location(kept).apply { parentFile?.mkdirs() }.writeBytes(comic)
        downloads.save(DownloadLibrary(listOf(kept)))
        KavitaProgressStore.open(context).remember(
            kept.id,
            KavitaOrigin(java.util.UUID.randomUUID().toString(), 7, 312, 55, 9004, 1),
        )
        var requests = 0
        var opened: Publication? = null

        tapTheEntry(
            serve(items = entryItems) { exchange ->
                requests++
                exchange.sendResponseHeaders(500, -1)
                exchange.close()
            },
            title = "Issue #3",
            sourceId = java.util.UUID.randomUUID().toString(),
            onOpen = { publication, _ -> opened = publication },
        )

        compose.waitUntil(10_000) { opened != null }
        assertEquals(0, requests)
        assertTrue("The kept file is still there.", downloads.location(kept).isFile)
    }

    @Test
    fun `the failure sentence offers Try again and asks the server once more`() {
        var requests = 0
        tapTheEntry(
            serve { exchange ->
                requests++
                exchange.sendResponseHeaders(500, -1)
                exchange.close()
            },
        )
        val retry = context.getString(R.string.catalogue_retry)
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(retry)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, requests)

        compose.onNodeWithText(retry).performClick()

        compose.waitUntil(10_000) { requests == 2 }
    }
}
