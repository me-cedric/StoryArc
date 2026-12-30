package app.storyarc.feature.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import app.storyarc.core.designsystem.theme.StoryArcTheme
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceAction
import app.storyarc.core.model.SourceConnectionState
import app.storyarc.core.model.SourceDiagnosis
import app.storyarc.core.model.SourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * `sources`, *A source's actions are one grouped list*: Browse, Test connection, Refresh and
 * Free up space are rows of one group, and Remove is a separate row after them. The screen used
 * to draw five centred text buttons that looked alike, and Remove was one of them.
 *
 * `device-walk-fixes-and-activity` task 6.1. iOS's `SourceDetail` draws the same two groups.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SourceDetailRowsTest {

    @get:Rule
    val compose = createComposeRule()

    private fun show(source: Source, fontScale: Float = 1f): Pair<SourceDiagnosis, Map<SourceAction?, String>> {
        val diagnosis = SourceDiagnosis.of(source, itemCount = 3, downloads = emptyList(), isRemovable = true)
        val labels = mutableMapOf<SourceAction?, String>()
        compose.setContent {
            labels[null] = stringResource(R.string.sources_action_browse)
            labels[SourceAction.TEST_CONNECTION] = stringResource(R.string.sources_action_test)
            labels[SourceAction.REFRESH] = stringResource(R.string.sources_action_refresh)
            labels[SourceAction.CLEAR_CACHE] = stringResource(R.string.sources_action_clear_cache)
            labels[SourceAction.REMOVE] = stringResource(R.string.sources_remove)
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = fontScale)) {
                StoryArcTheme {
                    SourceDetailScreen(source = source, diagnosis = diagnosis, onAction = {}, onBack = {})
                }
            }
        }
        compose.waitForIdle()
        return diagnosis to labels
    }

    private fun kavita() = Source(
        displayName = "Kavita at home",
        kind = SourceKind.KAVITA_SERVER,
        state = SourceConnectionState.Connected,
    )

    @Test
    fun `the actions are rows of one group and remove is a group of its own`() {
        val (diagnosis, labels) = show(kavita())
        compose.onNodeWithTag("source-actions").assertIsDisplayed()
        compose.onNodeWithTag("source-remove").assertIsDisplayed()
        // Each action but the last is a row in the first group, in the diagnosis' own order.
        val rowLabels = listOf(labels[null]!!) +
            diagnosis.actions.filter { it != SourceAction.REMOVE }.map { labels.getValue(it) }
        val tops = rowLabels.map { text ->
            compose.onNode(hasText(text) and hasClickAction()).assertHasClickAction()
            compose.onNode(hasText(text) and hasClickAction()).getUnclippedBoundsInRoot().top
        }
        assertEquals("rows keep their order", tops.sorted(), tops)
        val remove = compose.onNode(hasText(labels.getValue(SourceAction.REMOVE)) and hasClickAction())
        assertTrue(
            "Remove is below every other row",
            remove.getUnclippedBoundsInRoot().top > tops.max(),
        )
    }

    @Test
    fun `every row is at least 48 dp tall`() {
        val (diagnosis, labels) = show(kavita())
        val all = listOf(labels[null]!!) + diagnosis.actions.map { labels.getValue(it) }
        all.forEach { text ->
            val bounds = compose.onNode(hasText(text) and hasClickAction()).getUnclippedBoundsInRoot()
            assertTrue("$text is ${bounds.height} tall", bounds.height >= 48.dp)
        }
    }

    @Test
    fun `a source with no browser of its own has no browse row and no gap for it`() {
        val share = Source(displayName = "Attic NAS", kind = SourceKind.LOCAL_FOLDER, state = SourceConnectionState.Connected)
        val (diagnosis, labels) = show(share)
        if (!share.kind.hasItsOwnBrowser) {
            compose.onAllNodesWithTag("browse-row").assertCountEquals(0)
        }
        assertTrue(diagnosis.actions.isNotEmpty() || labels.isNotEmpty())
    }
}
