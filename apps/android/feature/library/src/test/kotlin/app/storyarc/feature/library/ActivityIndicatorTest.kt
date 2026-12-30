package app.storyarc.feature.library

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.storyarc.core.designsystem.theme.StoryArcTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * `background-activity`: one control on the main pages says what the app is doing, and a sheet
 * lists every job. Hidden while nothing runs, it names the lead job and offers a retry on a
 * failure.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ActivityIndicatorTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun job(
        id: String,
        kind: ActivityKind,
        title: String,
        state: ActivityState = ActivityState.Running,
        step: String? = null,
        progress: ActivityProgress = ActivityProgress.Indeterminate,
    ) = ActivityJob(id, kind, title, step, progress, state)

    private fun show(host: ActivityHost?) {
        compose.setContent {
            StoryArcTheme {
                CompositionLocalProvider(LocalActivity provides host) { ActivityAction() }
            }
        }
    }

    @Test
    fun `nothing runs and nothing is drawn`() {
        show(ActivityHost(emptyList()))
        compose.onNodeWithTag("activity-action").assertDoesNotExist()
    }

    @Test
    fun `no host and nothing is drawn`() {
        show(null)
        compose.onNodeWithTag("activity-action").assertDoesNotExist()
    }

    @Test
    fun `the control names the lead job and how many more run`() {
        val jobs = listOf(
            job("d", ActivityKind.Downloads, "Downloads"),
            job("s", ActivityKind.SourceRead, "Attic", step = "Series 3 of 40"),
        )
        show(ActivityHost(jobs))
        val expected = context.getString(R.string.activity_action_more, "Attic — Series 3 of 40", 1)
        compose.onNode(hasContentDescription(expected)).assertIsDisplayed()
    }

    @Test
    fun `a tap lists every job`() {
        val jobs = listOf(
            job("d", ActivityKind.Downloads, "Downloads", step = "2 left"),
            job("s", ActivityKind.SourceRead, "Attic", progress = ActivityProgress.Count(3, 12)),
        )
        show(ActivityHost(jobs))
        compose.onNodeWithTag("activity-action").performClick()
        compose.onNode(hasText("Downloads")).assertIsDisplayed()
        compose.onNode(hasText("Attic")).assertIsDisplayed()
        compose.onNode(hasText(context.getString(R.string.activity_count, 3, 12))).assertIsDisplayed()
    }

    @Test
    fun `a failed job offers try again and the retry reaches the runner`() {
        var retried: String? = null
        val failed = job("s", ActivityKind.SourceRead, "Attic", ActivityState.Failed, step = "No answer")
        show(ActivityHost(listOf(failed), onRetry = { retried = it.id }))
        compose.onNodeWithTag("activity-action").performClick()
        compose.onNode(hasText(context.getString(R.string.activity_try_again))).performClick()
        assertEquals("s", retried)
    }

    @Test
    fun `a failure also has a word, because colour is not the only signal`() {
        val failed = job("s", ActivityKind.SourceRead, "Attic", ActivityState.Failed, step = "No answer")
        show(ActivityHost(listOf(failed)))
        compose.onNodeWithTag("activity-action").performClick()
        compose.onNode(hasText(context.getString(R.string.activity_failed), substring = true)).assertIsDisplayed()
    }
}
