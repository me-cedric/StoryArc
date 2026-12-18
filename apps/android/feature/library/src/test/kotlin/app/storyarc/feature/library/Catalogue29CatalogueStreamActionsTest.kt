package app.storyarc.feature.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import app.storyarc.core.catalogue.OpdsAcquisition
import app.storyarc.core.catalogue.OpdsEntry
import app.storyarc.core.catalogue.OpdsPageStream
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
 * Catalogue entry 29: the actions of a catalogue entry that offers OPDS-PSE page streaming,
 * beside the download it also offers.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = CATALOGUE_QUALIFIERS)
class Catalogue29CatalogueStreamActionsTest {

    @get:Rule
    val compose = createComposeRule()

    private val entry = OpdsEntry(
        id = "harbour-lights-1",
        title = "Harbour Lights #1",
        acquisitions = listOf(
            OpdsAcquisition.of("https://library.example/f/1.cbz", "application/vnd.comicbook+zip", OpdsAcquisition.Kind.OPEN, 48_000_000),
        ),
        pageStream = OpdsPageStream.of("https://library.example/pse/1/{pageNumber}", 24),
    )

    private fun draw(look: Look) = compose.catalogue("29-catalogue-stream-actions", look) {
        Column(modifier = Modifier.padding(16.dp)) {
            CatalogueFormatChoice(
                entry = entry,
                isDownloaded = false,
                onTake = {},
                onRead = {},
                onStream = {},
                onRemove = {},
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
