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
 * Catalogue entry 30: the sheet that adds a WebDAV folder, at rest, with an address and a user
 * name typed.
 *
 * The content is drawn on a surface of the sheet's container colour. The sheet's own scrim and
 * drag handle belong to the system window and are not drawn here, as in entry 16.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = CATALOGUE_QUALIFIERS)
class Catalogue30AddWebDavSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private fun draw(look: Look) = compose.catalogue("30-add-webdav-sheet", look) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            WebDavForm(
                step = WebDavConnection.Step.Entering,
                address = "https://nas.local/dav/comics",
                user = "ann",
                password = "",
                canConnect = true,
                onAddress = {},
                onUser = {},
                onPassword = {},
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
