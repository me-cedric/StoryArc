package app.storyarc.feature.library

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import app.storyarc.core.designsystem.theme.StoryArcTheme
import app.storyarc.core.model.Download
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A keep that has finished is a book on the device, not a transfer: the page draws no
 * "Downloading" row for it. The running record is the control, so the test can fail.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class DetailFinishedKeepTest {

    @get:Rule
    val compose = createComposeRule()

    private fun draw(state: Download.State) {
        val book = CatalogueShelf.publications[0]
        val model = CatalogueShelf.viewModel(withCovers = true)
        compose.setContent {
            StoryArcTheme {
                PublicationDetailScreen(
                    publication = book,
                    viewModel = model,
                    isOnDevice = state.isFinished,
                    transfer = Download(
                        id = "komga:00000000-0000-0000-0000-0000000000cd:B1",
                        title = book.displayTitle,
                        remote = "http://10.0.2.2:5003/api/v1/books/B1/file",
                        mediaType = "",
                        state = state,
                    ),
                    onCopyFromLocation = {},
                    onRead = { _, _ -> },
                    onOpenPage = {},
                    onMark = { _, _ -> },
                    onBack = {},
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `a running keep draws the downloading row`() {
        draw(Download.State.Running)
        compose.onNodeWithText("Downloading").assertIsDisplayed()
    }

    @Test
    fun `a finished keep draws no downloading row`() {
        draw(Download.State.Finished)
        compose.onNodeWithText("Downloading").assertDoesNotExist()
    }
}
