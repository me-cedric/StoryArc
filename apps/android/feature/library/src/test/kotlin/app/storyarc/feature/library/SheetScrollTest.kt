package app.storyarc.feature.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The result of Connect was drawn below the fold of the add sheets, and the reader had to scroll
 * to find "Signed in as ..." and the Add button. The sheets scroll to the end when the step
 * changes, and not before: the form opens at its top.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class SheetScrollTest {

    @get:Rule
    val compose = createComposeRule()

    private var step by mutableStateOf("entering")
    private var tall by mutableStateOf(1200)
    private lateinit var state: androidx.compose.foundation.ScrollState

    private fun show() = compose.setContent {
        state = rememberScrollToEnd(step)
        Column(Modifier.height(400.dp).verticalScroll(state)) {
            Spacer(Modifier.height(tall.dp))
        }
    }

    @Test
    fun `the sheet opens at its top`() {
        show()
        compose.waitForIdle()

        assertEquals(0, state.value)
        assertTrue(state.maxValue > 0)
    }

    @Test
    fun `a new step brings the end of the sheet into view`() {
        show()
        compose.waitForIdle()

        step = "confirmed"
        tall = 1600 // the result is drawn in the same pass that changes the step
        compose.waitForIdle()

        assertTrue(state.maxValue > 0)
        assertEquals(state.maxValue, state.value)
    }
}
