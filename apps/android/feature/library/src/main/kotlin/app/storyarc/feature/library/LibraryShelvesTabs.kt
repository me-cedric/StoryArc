package app.storyarc.feature.library

import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette

/**
 * Library and Shelves, side by side, on a window with no sidebar.
 *
 * `collections-and-reading-lists`: Shelves "is one visible choice beside the library's own
 * views, and not only an entry in an overflow menu". A reader of a Kavita server found their
 * reading lists only through Library, `⋮`, Shelves. Material's answer to two peer views of
 * one destination is a secondary tab row, drawn under the bar of each. A window with a
 * sidebar carries Shelves there and draws no row. The overflow item stays for this release.
 */
@Composable
internal fun LibraryShelvesTabs(
    selectedShelves: Boolean,
    onLibrary: () -> Unit,
    onShelves: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalStoryArcPalette.current
    SecondaryTabRow(
        selectedTabIndex = if (selectedShelves) 1 else 0,
        modifier = modifier.testTag("library-shelves-tabs"),
        containerColor = palette.surfaceCanvas,
        contentColor = palette.textPrimary,
    ) {
        Tab(
            selected = !selectedShelves,
            onClick = onLibrary,
            text = { Text(stringResource(R.string.library_title)) },
        )
        Tab(
            selected = selectedShelves,
            onClick = onShelves,
            text = { Text(stringResource(R.string.shelves_title)) },
        )
    }
}
