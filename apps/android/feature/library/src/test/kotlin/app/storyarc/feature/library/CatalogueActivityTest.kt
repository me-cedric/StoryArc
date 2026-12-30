package app.storyarc.feature.library

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import app.storyarc.core.snapshots.CATALOGUE_QUALIFIERS
import app.storyarc.core.snapshots.Look
import app.storyarc.core.snapshots.catalogue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Catalogue entries 39 to 42: the activity control in a top bar, and the list it opens.
 *
 * `device-walk-fixes-and-activity` task 1.5. The sheet's own scrim is not drawn here: the list
 * is drawn as the sheet draws it, under a bar that carries the control.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = CATALOGUE_QUALIFIERS)
class CatalogueActivityTest {

    @get:Rule
    val compose = createComposeRule()

    private fun job(
        id: String,
        kind: ActivityKind,
        title: String,
        state: ActivityState = ActivityState.Running,
        step: String? = null,
        progress: ActivityProgress = ActivityProgress.Indeterminate,
    ) = ActivityJob(id, kind, title, step, progress, state)

    private val reading = job(
        "s", ActivityKind.SourceRead, "Attic", step = "Reading series", progress = ActivityProgress.Count(12, 40),
    )
    private val downloads = job(
        "d", ActivityKind.Downloads, "Downloads", step = "2 left", progress = ActivityProgress.Fraction(0.4f),
    )
    private val failed = job("f", ActivityKind.SourceRead, "Attic", ActivityState.Failed, step = "No answer")
    private val waiting = job("w", ActivityKind.LibrarySync, "Library sync", ActivityState.Waiting, step = "The place does not answer")

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Screen(jobs: List<ActivityJob>) {
        val host = ActivityHost(jobs)
        CompositionLocalProvider(LocalActivity provides host) {
            Column {
                TopAppBar(title = { Text("Library") }, actions = { ActivityAction() })
                // A surface, as the sheet is one: the list takes its text colour from it.
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { ActivityList(host) }
            }
        }
    }

    private fun draw(name: String, look: Look, jobs: List<ActivityJob>) =
        compose.catalogue(name, look) { Screen(jobs) }

    @Test fun runningLight() = draw("39-activity-running", Look.Light, listOf(reading))
    @Test fun runningDark() = draw("39-activity-running", Look.Dark, listOf(reading))
    @Test fun runningLargest() = draw("39-activity-running", Look.Largest, listOf(reading))

    @Test fun severalLight() = draw("40-activity-several", Look.Light, listOf(reading, downloads))
    @Test fun severalDark() = draw("40-activity-several", Look.Dark, listOf(reading, downloads))
    @Test fun severalLargest() = draw("40-activity-several", Look.Largest, listOf(reading, downloads))

    @Test fun failedLight() = draw("41-activity-failed", Look.Light, listOf(failed))
    @Test fun failedDark() = draw("41-activity-failed", Look.Dark, listOf(failed))
    @Test fun failedLargest() = draw("41-activity-failed", Look.Largest, listOf(failed))

    @Test fun waitingLight() = draw("42-activity-waiting", Look.Light, listOf(waiting))
    @Test fun waitingDark() = draw("42-activity-waiting", Look.Dark, listOf(waiting))
    @Test fun waitingLargest() = draw("42-activity-waiting", Look.Largest, listOf(waiting))
}
