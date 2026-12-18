package app.storyarc.feature.library

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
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
 * Catalogue entry 32: the sheet that adds an Audiobookshelf server, at rest, with an address and a
 * user name typed.
 *
 * The content is drawn on a surface of the sheet's container colour. The sheet's own scrim and
 * drag handle belong to the system window and are not drawn here, as in entry 31.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = CATALOGUE_QUALIFIERS)
class Catalogue32AddAudiobookshelfSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private fun draw(look: Look) = compose.catalogue("32-add-audiobookshelf-sheet", look) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            AudiobookshelfForm(
                step = AudiobookshelfConnection.Step.Entering,
                address = "audiobookshelf.example.com",
                username = "ann",
                secret = "",
                canConnect = true,
                onAddress = {},
                onUser = {},
                onSecret = {},
                onConnect = {},
                onTrust = {},
                onAdd = {},
            )
        }
    }

    @Test
    fun light() = draw(Look.Light)

    @Test
    fun dark() = draw(Look.Dark)

    @Test
    fun largest() = draw(Look.Largest)
}
