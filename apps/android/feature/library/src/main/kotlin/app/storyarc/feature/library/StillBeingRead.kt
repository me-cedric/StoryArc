package app.storyarc.feature.library

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.model.Publication
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceConnectionState
import app.storyarc.core.model.SourceKind
import app.storyarc.core.model.SourceRegistry

/**
 * How many sources have not put anything on the shelf yet.
 *
 * **The silence this ends.** A reader adds a Kavita server, opens the library, and sees the
 * shelf they already had. Nothing says the server is still being read, and `KavitaClient`
 * waits twenty seconds before giving up -- so for twenty seconds the app is indistinguishable
 * from one that ignored the source. `92deec66` ended the same silence one level down, in the
 * Kavita browser; this is the shelf's half of it.
 *
 * **Only a source that is still being asked.** A source that answered and holds nothing is
 * not waiting, and saying so for ever would be worse than saying nothing: the reader would
 * learn to ignore a line that is usually wrong. One that is unreachable is a different
 * sentence, which `LibraryAway` and the source's own screen already carry.
 *
 * A local folder is never counted. Its publications arrive from a walk this app is running
 * and the scan indicator already says so.
 *
 * Pure, so the rule can be asserted without a shelf. `StillBeingReadTest` is that assertion;
 * iOS's `StillBeingRead` is the twin.
 */
internal fun sourcesStillBeingRead(sources: List<Source>, publications: List<Publication>): Int {
    val answered = publications.mapNotNull { it.sourceId }.toSet()
    return sources.count { source ->
        source.kind != SourceKind.LOCAL_FOLDER &&
            source.state is SourceConnectionState.Connecting &&
            source.id !in answered
    }
}

/**
 * The line that says a source is still being read, or nothing when none is.
 *
 * Above the shelf and not over it, like every other notice here: `library-browsing` asks
 * that a notice "does not float over the shelf's content in a way that obscures a cover".
 * No source is named, for the reason a cover names none -- the shelf does not say where a
 * publication came from, and a notice that named the one library still answering would put
 * the same fact back on the same screen.
 */
@Composable
internal fun StillBeingReadNotice(
    sources: List<Source>,
    publications: List<Publication>,
    modifier: Modifier = Modifier,
) {
    val waiting = sourcesStillBeingRead(sources, publications)
    if (waiting == 0) return
    val palette = LocalStoryArcPalette.current

    Text(
        text = pluralStringResource(R.plurals.library_still_being_read, waiting, waiting),
        style = MaterialTheme.typography.labelLarge,
        color = palette.textSecondary,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = StoryArcSpace.gutter, vertical = StoryArcSpace.xs),
    )
}

/**
 * The quiet things the shelf says about itself, in one place.
 *
 * Two lines that never both apply: one says the shelf is last session's, the other says a
 * source has not finished being read. A shelf that is *both* cached and mid-read is
 * showing what it had while it waits, and the second line is the more useful of the two --
 * it is about now, where the first is about the last time anything was.
 */
/**
 * The one line the shelf's notice strip has to say about its sources.
 *
 * Which one is [LibraryNotice]'s answer, where the ranking is written down and a test can
 * reach it. It used to be the `if/else` that stood here, which is how the strip came to have
 * no way of saying that a refresh nobody pulled was running — the gap `sources`' *Refresh
 * visibility* was written for. iOS's `LibraryBottomBar` draws the same four.
 *
 * The moment the sources were last checked is read off the registry rather than held
 * separately, so this line and the source detail screen's *Last sync* row cannot disagree.
 */
internal fun libraryNoticeFor(
    cachedAtEpochMillis: Long?,
    refreshing: SourceRefreshOrigin?,
    registry: SourceRegistry,
    publications: List<Publication>,
    scanningFound: Int? = null,
): LibraryNotice = LibraryNotice.of(
    refreshing = refreshing,
    waiting = sourcesStillBeingRead(registry.sources, publications),
    cachedAtEpochMillis = cachedAtEpochMillis,
    checkedAtEpochMillis = registry.sources
        .mapNotNull { it.lastSuccessfulSyncEpochMillis }
        .maxOrNull(),
    scanningFound = scanningFound,
)

@Composable
internal fun LibraryNotices(
    cachedAtEpochMillis: Long?,
    refreshing: SourceRefreshOrigin?,
    registry: SourceRegistry,
    publications: List<Publication>,
    scanningFound: Int? = null,
    onCancelScan: () -> Unit = {},
) {
    val notice = libraryNoticeFor(cachedAtEpochMillis, refreshing, registry, publications, scanningFound)
    when (notice) {
        is LibraryNotice.Scanning -> ScanProgressNotice(notice.found, onCancelScan)
        is LibraryNotice.StillBeingRead -> StillBeingReadNotice(registry.sources, publications)
        is LibraryNotice.Cached -> CachedNotice(notice.atEpochMillis)
        LibraryNotice.Refreshing -> RefreshingNotice()
        is LibraryNotice.Checked -> CheckedNotice(notice.atEpochMillis)
        LibraryNotice.Nothing -> Unit
    }
}
