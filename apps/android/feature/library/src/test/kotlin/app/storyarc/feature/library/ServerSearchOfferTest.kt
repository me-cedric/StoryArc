package app.storyarc.feature.library

import app.storyarc.core.model.LibraryQuery
import app.storyarc.core.model.LibraryScope
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceKind
import app.storyarc.core.model.SourceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `kavita-server` asks that a search within a server can go to the server. Komga and
 * Audiobookshelf servers are browsed the same way, so the offer names them too. iOS's
 * `ServerSearchOfferTests` makes the same claims.
 */
class ServerSearchOfferTest {

    private fun offer(kind: SourceKind, search: String = "saga"): Source? {
        val source = Source(displayName = "Home", kind = kind)
        val query = LibraryQuery(search = search, scope = LibraryScope.OneSource(source.id))
        return searchOfferServer(SourceRegistry(listOf(source)), query)
    }

    @Test
    fun `each kind of server is offered, with a term typed`() {
        listOf(SourceKind.KAVITA_SERVER, SourceKind.KOMGA_SERVER, SourceKind.AUDIOBOOKSHELF_SERVER)
            .forEach { assertEquals(it, offer(it)?.kind) }
    }

    @Test
    fun `a folder, a share and a catalogue are not`() {
        listOf(SourceKind.LOCAL_FOLDER, SourceKind.NETWORK_SHARE, SourceKind.OPDS_CATALOG)
            .forEach { assertNull(offer(it)) }
    }

    @Test
    fun `nothing is offered until a term is typed`() {
        assertNull(offer(SourceKind.KOMGA_SERVER, search = "  "))
    }
}
