package app.storyarc.feature.library

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.storyarc.core.komga.KomgaAddress
import app.storyarc.core.komga.KomgaBook
import app.storyarc.core.komga.KomgaMedia
import app.storyarc.core.komga.KomgaReadProgress
import app.storyarc.core.komga.KomgaSync
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import app.storyarc.core.persistence.KomgaOrigin
import app.storyarc.core.persistence.KomgaProgressStore
import app.storyarc.core.persistence.KomgaUnsent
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

/** The same cases as iOS's `KomgaSyncTests`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KomgaSyncTest {
    private val application: Application get() = ApplicationProvider.getApplicationContext()
    private lateinit var server: HttpServer
    private val seen = mutableListOf<String>()
    private val sourceId = UUID.randomUUID().toString()
    private val origin = KomgaOrigin(sourceId, "b1", pages = 60)
    private val identity = PublicationIdentity(serverIdentifier = origin.serverIdentifier)

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            seen += "${exchange.requestMethod} ${exchange.requestURI.rawPath}"
            exchange.requestBody.readBytes()
            exchange.sendResponseHeaders(204, -1)
            exchange.close()
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun pull(serverPage: Int, localIndex: Int): Pair<KomgaProgressStore, ReadingProgress?> = runBlocking {
        val store = KomgaProgressStore.open(application)
        val progress = ProgressStore.inMemory(application)
        store.remember(identity.stableId, origin)
        progress.save(ReadingProgress(identity, ReadingPosition.Page(localIndex, 60), updatedAtEpochMillis = 1))
        store.hold(KomgaUnsent(origin, page = localIndex + 1, completed = false))
        val book = KomgaBook(
            id = "b1", media = KomgaMedia(status = "READY", pagesCount = 60),
            readProgress = KomgaReadProgress(page = serverPage),
        )
        val address = KomgaAddress.from("http://localhost:${server.address.port}", "key")!!
        KomgaSync.pull(listOf(book), sourceId, address, store, progress)
        store to progress.progressForStableId(identity.stableId)
    }

    @Test
    fun aHeldWriteIsDroppedWhenTheServerIsFurtherAndTheServerPositionIsKept() {
        val (store, saved) = pull(serverPage = 50, localIndex = 9)
        assertTrue("nothing is sent: $seen", seen.isEmpty())
        assertTrue(store.unsent().isEmpty())
        assertEquals(ReadingPosition.Page(49, 60), saved?.position)
        // The store keeps the stamp as a progression only, so compare by fraction.
        assertEquals(saved?.position?.fraction, saved?.syncedPosition?.fraction)
    }

    @Test
    fun aHeldWriteIsStillSentWhenThisDeviceIsFurther() {
        val (store, saved) = pull(serverPage = 5, localIndex = 29)
        assertEquals(listOf("PATCH /api/v1/books/b1/read-progress"), seen)
        assertTrue(store.unsent().isEmpty())
        assertEquals(ReadingPosition.Page(29, 60), saved?.position)
    }
}
