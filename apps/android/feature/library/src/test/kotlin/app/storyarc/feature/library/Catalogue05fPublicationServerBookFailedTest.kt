package app.storyarc.feature.library

import androidx.compose.ui.test.junit4.v2.createComposeRule
import app.storyarc.core.snapshots.CATALOGUE_QUALIFIERS
import app.storyarc.core.snapshots.Look
import app.storyarc.core.snapshots.catalogue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import java.util.UUID
import app.storyarc.core.model.Download
import app.storyarc.core.model.DownloadFailure
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Catalogue entry 5f: a server book whose keep failed. The page says why and still offers Download. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = CATALOGUE_QUALIFIERS)
class Catalogue05fPublicationServerBookFailedTest {

    @get:Rule
    val compose = createComposeRule()

    private fun draw(look: Look) = compose.catalogue(
        "05f-publication-server-book-failed",
        look,
        act = { onNodeWithText("This catalogue refused the sign-in it was given.").assertIsDisplayed() },
    ) {
        val book = CatalogueShelf.publications[0]
        val model = CatalogueShelf.viewModel(withCovers = true)
        PublicationDetailScreen(
            publication = book,
            viewModel = model,
            isOnDevice = false,
            transfer = Download(
                id = "komga:$SERVER:B1",
                title = book.displayTitle,
                remote = "http://10.0.2.2:5003/api/v1/books/B1/file",
                mediaType = "",
                state = Download.State.Failed(DownloadFailure.Unauthorized.stored, 3),
            ),
            onCopyFromLocation = {},
            onRead = { _, _ -> },
            onOpenPage = {},
            onMark = { _, _ -> },
            onBack = {},
        )
    }

    @Test
    fun light() = draw(Look.Light)

    @Test
    fun dark() = draw(Look.Dark)

    @Test
    fun largest() = draw(Look.Largest)
}

private val SERVER: UUID = UUID.fromString("00000000-0000-0000-0000-0000000000cd")
