package app.storyarc.feature.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import app.storyarc.core.model.LibraryLayout
import app.storyarc.core.model.LibraryQuery
import app.storyarc.core.model.MatchGroup
import app.storyarc.core.model.Publication
import app.storyarc.core.model.Source

/**
 * The covers themselves, as a grid or as a list.
 *
 * Its own composable so the screen above reads as the four states it has, rather than as
 * one of them written out at length inside a `when`. The search field and the controls are
 * not here: they belong above the refreshable area, and the reader keeps them while the
 * shelf scrolls.
 */
@Composable
internal fun Shelf(
    viewModel: LibraryViewModel,
    publications: List<Publication>,
    continueReading: List<Publication>,
    groups: List<MatchGroup>,
    query: LibraryQuery,
    layout: LibraryLayout,
    availability: LibraryAvailability,
    downloads: DownloadFilter,
    grouping: LibraryGrouping,
    selection: LibrarySelection,
    onSelectionChange: (LibrarySelection) -> Unit,
    /** Opens the book. Reached only from the continue-reading row, which offers a resume. */
    onOpen: (Publication, String) -> Unit,
    /** Opens a publication's page. Reached from every cover, in either layout. */
    onOpenPage: (Publication) -> Unit,
    onOpenSeries: (String) -> Unit,
    actions: PublicationActionCallbacks,
    /** *More from this library* at the foot: the sources, and what a tap on one does. */
    onMoreFrom: (Source) -> Unit,
    sources: List<Source>,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        val resume: (Publication) -> Unit = { publication ->
            viewModel.location(publication)?.let { onOpen(publication, it) }
        }
        // Read once per composition rather than per recomposition: the settings blob is
        // decoded on every call, and a language change recreates the activity, which takes
        // this composition with it. What it is for is [rememberShelfDivision].
        val locale = remember { viewModel.readerLocale() }

        // `library-browsing`: a series is one cell. See [ShelfRows].
        val rows = rememberShelfRows(publications, groups.isNotEmpty(), selection.isActive, grouping)
        val shelved = rows.shelved
        // What is drawn, which the headings are cut for too. See [libraryFallsBackToList].
        val drawn =
            if (libraryFallsBackToList(layout, LocalDensity.current.fontScale)) LibraryLayout.LIST else layout
        // The headings and the alphabet, which move together. See [ShelfDivision].
        val (sections, rail) = rememberShelfDivision(shelved, query, groups, drawn, locale)
        val narrowing = query.isNarrowed || selection.isActive ||
            availability.isNarrowing || downloads.isActive
        if (drawn == LibraryLayout.GRID) {
            CoverGrid(
                publications = shelved,
                viewModel = viewModel,
                // Hidden while a search or filter is running: the row is a shortcut to
                // what you were reading, and showing publications the query excluded
                // reads as a bug. Hidden while picking as well: a cover that opened one
                // mid-selection would throw away everything the reader had chosen.
                continueReading = if (narrowing) emptyList() else continueReading,
                sections = sections,
                seriesRows = rows.series,
                onOpenSeries = { onOpenSeries(it.name) },
                onBrowse = onMoreFrom, sources = sources,
                onOpen = onOpenPage,
                onResume = resume,
                actions = actions,
                selection = selection.ids.takeIf { selection.isActive },
                onToggle = { onSelectionChange(selection.toggle(it.id)) },
                rail = rail,
            )
        } else {
            CoverList(
                publications = shelved,
                viewModel = viewModel,
                onBrowse = onMoreFrom, sources = sources,
                onOpen = onOpenPage,
                selection = selection.ids.takeIf { selection.isActive },
                onToggle = { onSelectionChange(selection.toggle(it.id)) },
                actions = actions,
                groups = groups,
                // Cut with one column, so the list divides a shelf the grid leaves whole.
                sections = sections,
                // The same rows and the same series map the grid takes. The list used to
                // take the collapsed rows and know nothing about series, so a row standing
                // for one opened its first issue and the rest were unreachable here.
                seriesRows = rows.series,
                onOpenSeries = { onOpenSeries(it.name) },
                rail = rail,
            )
        }
    }
}
