package app.storyarc.feature.settings

import android.content.Context
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.persistence.ProgressStore
import app.storyarc.core.persistence.ReadingTimeStore
import app.storyarc.core.snapshots.CATALOGUE_QUALIFIERS
import app.storyarc.core.snapshots.Look
import app.storyarc.core.snapshots.catalogue
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The reading statistics at the top of Privacy: three days in a row, an hour in all. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = CATALOGUE_QUALIFIERS)
class Catalogue28ReadingStatisticsTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun draw(look: Look) {
        val time = ReadingTimeStore.open(context)
        time.clear()
        repeat(3) { time.add(1_200, System.currentTimeMillis() - it * 86_400_000L) }
        // Something in the cache and in the history, so the Clear buttons are drawn enabled.
        File(context.cacheDir, "page.bin").writeBytes(ByteArray(4_096))
        runBlocking {
            ProgressStore.open(context).mark(PublicationIdentity(normalizedPath = "/comics/bone.cbz"), true, System.currentTimeMillis())
        }
        compose.catalogue(
            "28-reading-statistics",
            look,
            act = {
                onNodeWithText(context.getString(R.string.settings_privacy)).performClick()
                // The statistics are read off the main thread.
                waitUntil(5_000) {
                    onAllNodesWithText(context.getString(R.string.privacy_stats)).fetchSemanticsNodes().isNotEmpty()
                }
            },
        ) { CatalogueSettings.Screen() }
    }

    @Test
    fun light() = draw(Look.Light)

    @Test
    fun dark() = draw(Look.Dark)

    @Test
    fun largest() = draw(Look.Largest)
}
