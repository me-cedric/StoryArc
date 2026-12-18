package app.storyarc

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.lifecycleScope
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.feature.library.LibraryScreen
import app.storyarc.feature.library.SearchScreen
import app.storyarc.feature.library.SourceRetryTriggers
import app.storyarc.feature.library.probe
import app.storyarc.feature.library.reconcileWatchedFolders
import app.storyarc.feature.library.retryUnreachableSources
import app.storyarc.navigation.AppDestination
import app.storyarc.navigation.AppSheet
import app.storyarc.navigation.Screen
import kotlinx.coroutines.launch

/**
 * The root of a destination — what is on screen when nothing is stacked on it.
 *
 * Exhaustive over the four, which is the property the whole rewrite exists to have: there is
 * no fifth branch, no combination of flags, and **nothing a configured source can add**. The
 * fourth arrived because the app put it there once, not because anything was configured, and
 * the `when` has no `else` so a fifth is a compile error rather than a blank screen.
 */
@Composable
internal fun Destination(host: AppHost, destination: AppDestination) {
    // 10.5: here rather than inside `LibraryScreen`, so the foreground reconcile runs
    // whichever of the four destinations is on screen. `reconcileWatchedFolders` used to
    // run only while the library destination was composed, so returning to the foreground
    // on Home or Downloads reconciled nothing until the reader happened to visit it.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { host.library.reconcileWatchedFolders() }
    when (destination) {
        AppDestination.HOME -> HomeDestination(host)
        AppDestination.LIBRARY -> LibraryDestination(host)
        AppDestination.DOWNLOADS -> DownloadsDestination(host)
        AppDestination.SEARCH -> SearchDestination(host)
    }
}

/**
 * Search on its own page, over every configured source.
 *
 * The same two verbs the library's grid uses, and for the same reason `publication-detail`
 * gives: a result the device already holds is a cover like any other and leads to its page,
 * while a result only a server has is not a publication yet and is followed to the server
 * with the question carried across.
 */
@Composable
private fun SearchDestination(host: AppHost) {
    SearchScreen(
        viewModel = host.library,
        pins = host.dependencies.pins,
        onOpenPage = host.openPage,
        onFollowToSource = { source, term -> host.browse(source, term) },
        onMark = host::mark,
        // The same three sheets `LibraryDestination` passes, from the same host.
        // `navigation-shell` asks the search page's empty state for "the same way of adding a
        // source that the library's own empty state offers", and the library's offers five —
        // so two of them wired and three missing was the requirement half-met, on the one
        // screen a reader with no books at all is most likely to be standing on.
        onAddCatalogue = { host.sheet(AppSheet.AddOnlineLibrary) },
        onAddKavita = { host.sheet(AppSheet.AddKavita) },
        onAddKomga = { host.sheet(AppSheet.AddKomga) },
        onAddAudiobookshelf = { host.sheet(AppSheet.AddAudiobookshelf) },
        onAddShare = { host.sheet(AppSheet.AddSharedFolder) },
    )
}

/** The whole library, unchanged by this slice beyond the frame it now sits in. */
@Composable
private fun LibraryDestination(host: AppHost) {
    val dependencies = host.dependencies

    // The two occasions `sources`' *Retry policy* names beside the backoff — connectivity
    // regained, and the app returning to the foreground. Here rather than inside the library,
    // beside `onProbeSources` below, because a probe needs the secrets and the pinned
    // certificates and those are the app layer's. `SourceReachability` decides whether either
    // occasion earns a request; this only reports that one happened.
    SourceRetryTriggers { trigger ->
        host.library.probe(trigger, dependencies.credentials, dependencies.pins, host.isReading())
    }

    LibraryScreen(
        viewModel = host.library,
        pins = dependencies.pins,
        // The same store the view model reads its query and layout from. The availability
        // axis and the download group are not on the query, so the shelf writes them down
        // itself — see `LibraryPreferences.availability`.
        preferences = dependencies.libraryPreferences,
        // Two verbs, because `publication-detail` makes them two: `onOpen` is reached only
        // from the continue-reading row, which offers a resume, and every cover in the grid,
        // the list and the search results reaches `onOpenPage` instead.
        onOpen = host.open,
        onOpenPage = host.openPage,
        // `library-browsing`: a series is one row, and opening it lists its publications.
        onOpenSeries = { host.navigate { push(Screen.SeriesShelf(it)) } },
        onOpenSettings = {
            // Re-read on the way in, so a download made since the last look is on the
            // screen rather than one visit behind it.
            host.downloads.value = dependencies.downloads.library()
            host.navigate { push(Screen.Settings()) }
        },
        onBrowse = { source -> host.browse(source, "") },
        // `library-browsing`: what *more from this library* offers is the rest of **this**
        // library, "rendered by the same grid, the same cells and the same publication page
        // as everything else" — not the source's catalogue browser, which draws its own.
        onMoreFrom = { source ->
            host.navigate { push(Screen.SourceShelf(source.id, source.displayName)) }
        },
        // `kavita-server`: a search within a Kavita source goes to the server. The library's
        // own field filters the local index; this carries the question across, and the
        // browser opens with it.
        onSearchOnServer = { source, term -> host.browse(source, term) },
        onAddCatalogue = { host.sheet(AppSheet.AddOnlineLibrary) },
        onAddKavita = { host.sheet(AppSheet.AddKavita) },
        onAddKomga = { host.sheet(AppSheet.AddKomga) },
        onAddAudiobookshelf = { host.sheet(AppSheet.AddAudiobookshelf) },
        onAddShare = { host.sheet(AppSheet.AddSharedFolder) },
        onProbeSources = { origin ->
            // Asks every source once and then keeps asking while anything is away, per
            // `sources`' backoff. Stopped when the library leaves the screen, which is when
            // nobody is looking at the answer.
            host.library.retryUnreachableSources(
                dependencies.credentials,
                dependencies.pins,
                // Checked each time the loop comes round, not once here: `sources`' automatic
                // recovery must not "interrupt reading", and the loop used to run straight
                // through a chapter — every 5 s, then every 10, up to every 5 minutes.
                isReading = host.isReading,
                // Who asked, so the pull indicator can follow a pull that walks no folder
                // and the shelf's strip can stay quiet for it. Only the first probe of the
                // loop carries it; every later one is the backoff.
                origin = origin,
            )
        },
        onMark = { publication, isRead ->
            host.library.mark(
                publication,
                isRead,
                dependencies.kavitaProgress,
                dependencies.credentials,
            )
        },
        removedDownload = host.removed.value?.download?.title,
        onUndoRemoval = {
            host.activity.lifecycleScope.launch {
                host.removed.value?.let { host.downloads.value = it.undo(host.downloads.value) }
                host.removed.value = null
            }
        },
        onAddToServerList = { publication, list ->
            host.library.addToServerList(
                publication,
                list,
                dependencies.kavitaProgress,
                dependencies.credentials,
            )
        },
        onOpenShelves = { host.navigate { push(Screen.Shelves) } },
    )
}

/** Open the library at its root — the way out of an empty destination. */
internal fun AppHost.goToLibrary() {
    navigate { open(AppDestination.LIBRARY) }
}

/**
 * A destination's own frame: its large title, and the content under it.
 *
 * Material's `Scaffold` rather than a bare column, for the window insets alone — the
 * navigation shell consumes the bottom one now, and the status bar is still to pay for. The
 * flexible app bars the design direction asks for belong to the Home and Downloads slices;
 * what this owes them is a frame that is already correct about insets.
 *
 * It used to say the shell "has already taken" the bottom inset and then discard the
 * Scaffold's bottom padding for a fixed 32 dp. The first half was half true — the shell took
 * the bar's *height* and not its *inset* — and the second half is why the belief was never
 * caught. Both halves are fixed: the shell consumes, and this reads what it is given.
 */
@Composable
internal fun DestinationScaffold(title: String, content: LazyListScope.() -> Unit) {
    val palette = LocalStoryArcPalette.current
    Scaffold(containerColor = palette.surfaceCanvas) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + StoryArcSpace.md,
                bottom = padding.calculateBottomPadding() + StoryArcSpace.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(StoryArcSpace.lg),
        ) {
            item {
                Text(
                    text = title,
                    style = MaterialTheme.typography.displaySmall,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = StoryArcSpace.gutter),
                )
            }
            content()
        }
    }
}

/**
 * A destination with nothing in it yet.
 *
 * One sentence and one action, composed by hand: Material publishes no empty-state
 * component, and importing iOS's `ContentUnavailableView` shape would be the port failure
 * this revamp exists to avoid. The destination stays present and selectable — one that
 * disappeared would teach a reader nothing.
 */
@Composable
internal fun EmptyDestination(sentence: String, onOpenLibrary: () -> Unit) {
    val palette = LocalStoryArcPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = StoryArcSpace.gutter, vertical = StoryArcSpace.xl),
        verticalArrangement = Arrangement.spacedBy(StoryArcSpace.lg),
    ) {
        Text(
            text = sentence,
            style = MaterialTheme.typography.bodyLarge,
            color = palette.textSecondary,
        )
        Button(onClick = onOpenLibrary) {
            Text(stringResource(R.string.destination_open_library))
        }
    }
}
