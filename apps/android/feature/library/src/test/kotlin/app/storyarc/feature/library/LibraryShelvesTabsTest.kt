package app.storyarc.feature.library

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import app.storyarc.core.designsystem.theme.StoryArcTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * `collections-and-reading-lists`, *Shelves are visible, not hidden in a menu*: on a window
 * with no sidebar, Shelves is one visible choice beside the library's own view.
 *
 * `device-walk-fixes-and-activity` task 5.3. iOS draws the same two choices as a segmented
 * picker in the Library navigation bar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryShelvesTabsTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val library get() = context.getString(R.string.library_title)
    private val shelves get() = context.getString(R.string.shelves_title)

    private fun show(onShelvesSelected: Boolean, onLibrary: () -> Unit = {}, onShelves: () -> Unit = {}) {
        compose.setContent {
            StoryArcTheme {
                LibraryShelvesTabs(selectedShelves = onShelvesSelected, onLibrary = onLibrary, onShelves = onShelves)
            }
        }
    }

    @Test
    fun `both choices are visible and the current one is selected`() {
        show(onShelvesSelected = false)

        compose.onNode(hasText(library)).assertIsSelected()
        compose.onNode(hasText(shelves)).assertIsNotSelected()
    }

    @Test
    fun `the shelves choice is the selected one on the shelves screen`() {
        show(onShelvesSelected = true)

        compose.onNode(hasText(shelves)).assertIsSelected()
        compose.onNode(hasText(library)).assertIsNotSelected()
    }

    @Test
    fun `tapping a choice asks for that destination`() {
        var asked = ""
        show(onShelvesSelected = false, onLibrary = { asked += "library;" }, onShelves = { asked += "shelves;" })

        compose.onNode(hasText(shelves)).performClick()
        compose.onNode(hasText(library)).performClick()

        assertEquals("shelves;library;", asked)
    }

    @Test
    fun `each choice is at least 48 dp tall`() {
        show(onShelvesSelected = false)

        listOf(library, shelves).forEach { label ->
            val height = compose.onNode(hasText(label)).getUnclippedBoundsInRoot().height
            assertTrue("$label is $height tall", height >= 48.dp)
        }
    }
}
