package app.storyarc.feature.library

import app.storyarc.core.kavita.KavitaAddress
import app.storyarc.core.model.RememberedShelf
import app.storyarc.core.model.RememberedShelfKind
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `collections-and-reading-lists`: a server's shelves reach Home without opening Shelves first.
 *
 * Every read of a Kavita source writes that source's shelves down. This is the rule it follows,
 * one source at a time, because a read covers one server and the others' shelves are not its to
 * change.
 */
class ServerShelvesRememberedTest {
    private val a = UUID.fromString("6f1a4a8e-0000-4000-8000-00000000000a")
    private val b = UUID.fromString("6f1a4a8e-0000-4000-8000-00000000000b")

    private fun page(id: UUID) = KavitaPage(id.toString(), "Kavita", KavitaAddress("http://localhost", "key"))

    private fun shelf(source: UUID, id: Int, title: String, list: Boolean) =
        ServerShelf(page(source), id, title, isList = list)

    private fun titles(shelves: List<RememberedShelf>, source: UUID, kind: RememberedShelfKind) =
        shelves.filter { it.sourceId == source && it.kind == kind }.map { it.title }.sorted()

    @Test
    fun `a read that returns collections and lists writes them`() {
        val written = HomeShelfIndex.remembering(
            a,
            collections = listOf(shelf(a, 1, "Image", list = false)),
            lists = listOf(shelf(a, 2, "Crisis", list = true)),
            previous = emptyList(),
        )

        assertEquals(listOf("Image"), titles(written, a, RememberedShelfKind.COLLECTION))
        assertEquals(listOf("Crisis"), titles(written, a, RememberedShelfKind.READING_LIST))
    }

    @Test
    fun `a later read replaces what the earlier one wrote`() {
        val first = HomeShelfIndex.remembering(
            a, listOf(shelf(a, 1, "Old", false)), listOf(shelf(a, 2, "Gone", true)), emptyList(),
        )
        val second = HomeShelfIndex.remembering(
            a, listOf(shelf(a, 3, "New", false)), listOf(shelf(a, 4, "Fresh", true)), first,
        )

        assertEquals(listOf("New"), titles(second, a, RememberedShelfKind.COLLECTION))
        assertEquals(listOf("Fresh"), titles(second, a, RememberedShelfKind.READING_LIST))
    }

    @Test
    fun `a request that did not answer keeps what was remembered for that kind`() {
        val first = HomeShelfIndex.remembering(
            a, listOf(shelf(a, 1, "Image", false)), listOf(shelf(a, 2, "Crisis", true)), emptyList(),
        )
        // Collections did not answer; lists answered with a new set.
        val second = HomeShelfIndex.remembering(a, null, listOf(shelf(a, 5, "Event", true)), first)

        assertEquals(listOf("Image"), titles(second, a, RememberedShelfKind.COLLECTION))
        assertEquals(listOf("Event"), titles(second, a, RememberedShelfKind.READING_LIST))
        assertEquals(first, HomeShelfIndex.remembering(a, null, null, first))
    }

    @Test
    fun `an answer with none empties that server's shelves only`() {
        val first = HomeShelfIndex.remembering(
            a, listOf(shelf(a, 1, "Image", false)), emptyList(), emptyList(),
        ) + HomeShelfIndex.remembering(b, listOf(shelf(b, 1, "Other", false)), emptyList(), emptyList())

        val second = HomeShelfIndex.remembering(a, emptyList(), emptyList(), first)

        assertEquals(emptyList<String>(), titles(second, a, RememberedShelfKind.COLLECTION))
        assertEquals(listOf("Other"), titles(second, b, RememberedShelfKind.COLLECTION))
    }

    @Test
    fun `a shelf that is still there keeps the count its home card cached`() {
        val cached = HomeShelfIndex.remembering(a, listOf(shelf(a, 1, "Image", false)), emptyList(), emptyList())
            .map { it.counted(12, null) }

        val again = HomeShelfIndex.remembering(a, listOf(shelf(a, 1, "Image", false)), emptyList(), cached)

        assertEquals(12, again.single().count)
    }

    private fun source(path: String): String {
        val module = File(requireNotNull(System.getProperty("storyarc.library.projectDir")))
        return File(module, path).readText()
    }

    @Test
    fun `a Kavita read writes the shelves, and the view model hands it the preferences to write to`() {
        val library = source("src/main/kotlin/app/storyarc/feature/library/ServerLibrary.kt")
        val viewModel = source("src/main/kotlin/app/storyarc/feature/library/LibraryViewModel.kt")
        assertTrue(
            "ServerLibrary's Kavita branch no longer remembers the server's shelves.",
            library.contains("rememberShelves(source, address, client, preferences)"),
        )
        assertTrue(
            "readServers no longer passes the preferences, so nothing could be written.",
            viewModel.substringAfter("fun readServers(").substringBefore("adoptPartialSources")
                .contains("preferences,"),
        )
    }

    @Test
    fun `a server that answered with no shelves leaves Home with no shelf heading`() {
        val remembered = HomeShelfIndex.remembering(
            a,
            collections = emptyList(),
            lists = emptyList(),
            previous = emptyList(),
        )
        val listing = HomeShelfIndex.assemble(
            shelves = app.storyarc.core.model.Shelves(),
            publications = emptyList(),
            remembered = remembered,
            openableSources = mapOf(a to "Kavita"),
        )

        assertTrue(listing.isEmpty)
    }
}
