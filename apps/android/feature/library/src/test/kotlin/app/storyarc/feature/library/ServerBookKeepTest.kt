package app.storyarc.feature.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.storyarc.core.audiobookshelf.AbsError
import app.storyarc.core.audiobookshelf.AbsOrigin
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.komga.KomgaError
import app.storyarc.core.model.AppSettings
import app.storyarc.core.model.Download
import app.storyarc.core.model.DownloadFailure
import app.storyarc.core.model.MetadataOrigin
import app.storyarc.core.model.Publication
import app.storyarc.core.model.PublicationFormat
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.persistence.DownloadStore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A Komga or Audiobookshelf book kept from the library is the row it came from, and a keep that
 * fails says so. iOS's `ServerBookKeepTests` asserts the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ServerBookKeepTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val source = UUID.randomUUID()

    private fun row(remoteId: String) = Publication(
        identity = PublicationIdentity(
            serverIdentifier = PublicationIdentity.ServerIdentifier(source, remoteId),
        ),
        format = PublicationFormat.CBZ,
        displayTitle = "series-1 #1",
        origin = MetadataOrigin.AUTHORITATIVE,
        sourceId = source,
    )

    @Test
    fun `a kept book is adopted into the row it came from, at once`() {
        val store = DownloadStore.open(context)
        val library = LibraryViewModel(context.applicationContext as android.app.Application, downloadStore = store)
        val listed = row("book:B1")
        library._publications.value = listOf(listed)
        val path = File(store.directory, "komga/kept.cbz").path
        val kept = listed.copy(
            identity = PublicationIdentity(
                serverIdentifier = listed.identity.serverIdentifier,
                normalizedPath = path,
            ),
        )

        library.adoptKept(kept, path)

        assertEquals("The kept book became a second row.", 1, library.publications.value.size)
        assertEquals(path, library.location(listed))
        assertTrue("The row is not on this device after the keep.", library.isOnDevice(listed))
    }

    @Test
    fun `a launch gives a kept Audiobookshelf folder to its row`() = runBlocking {
        val library = LibraryViewModel(context.applicationContext as android.app.Application, downloadStore = DownloadStore.open(context))
        val listed = row("abs:li_1")
        library._publications.value = listOf(listed)
        // A folder has no download record, so only its origin note names the row.
        val folder = File(context.filesDir, "audiobookshelf/$source/Title").apply { mkdirs() }
        AbsOrigin(source.toString(), "li_1", listOf(1.0)).write(folder)

        library.adoptKeptAudiobookshelf()

        assertEquals(folder.absolutePath, library.location(listed))
        assertEquals("The folder became a second row.", 1, library.publications.value.size)
    }

    @Test
    fun `a failed keep leaves a record the queue can say why of`() {
        val queue = DownloadQueue(
            context,
            CertificatePins(),
            DownloadStore.open(context),
            settings = { AppSettings(downloadOverWifiOnly = false) },
            onWifi = MutableStateFlow(true),
        )
        val id = KomgaOpening.downloadId("B1", source)

        queue.recordFailure(
            Download(id = id, sourceId = source, title = "series-1 #1", remote = "https://komga.invalid/b", mediaType = ""),
            DownloadFailure.Http(404),
        )

        val state = queue.library.value[id]?.state as? Download.State.Failed
        assertEquals(DownloadFailure.Http(404), DownloadFailure.of(state?.reason ?: ""))
    }

    @Test
    fun `what a server answers is said in the queue's own words`() {
        assertEquals(DownloadFailure.Http(404), ServerBookKeep.reason(KomgaError.RouteMissing("v1/books/B1")))
        assertEquals(DownloadFailure.Http(500), ServerBookKeep.reason(KomgaError.Http(500)))
        assertEquals(DownloadFailure.Unauthorized, ServerBookKeep.reason(KomgaError.Unauthorized))
        assertEquals(DownloadFailure.Http(404), ServerBookKeep.reason(AbsError.NotFound()))
        assertEquals(DownloadFailure.Unauthorized, ServerBookKeep.reason(AbsError.Refused()))
        assertEquals(DownloadFailure.Unreachable, ServerBookKeep.reason(KomgaError.Unreachable))
    }

    @Test
    fun `a Komga or Audiobookshelf row of a reachable source can be kept`() {
        assertTrue(ServerBookKeep.canKeep(row("book:B1")) { it == source })
        assertTrue(ServerBookKeep.canKeep(row("abs:li_1")) { it == source })
    }

    @Test
    fun `a row whose source has no secret, or that is no server book, cannot be kept`() {
        assertFalse(ServerBookKeep.canKeep(row("book:B1")) { false })
        assertFalse(ServerBookKeep.canKeep(row("abs:li_1")) { false })
        assertFalse(ServerBookKeep.canKeep(row("opds:x")) { true })
        assertFalse(ServerBookKeep.canKeep(row("chapter:7")) { true })
    }

    @Test
    fun `a Komga row's failed keep is found under the queue's id, an Audiobookshelf row's under its own`() {
        assertEquals(KomgaOpening.downloadId("B1", source), ServerBookKeep.recordId(row("book:B1")))
        val abs = row("abs:li_1")
        assertEquals(abs.id, ServerBookKeep.recordId(abs))
        assertNull(ServerBookKeep.recordId(row("opds:x")))
    }
}
