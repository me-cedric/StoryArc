package app.storyarc.feature.library

import app.storyarc.core.model.RememberedShelfKind
import org.junit.Assert.assertEquals
import org.junit.Test

/** A Home heading carries its kind, so the shelves screen opens on that section (task 5.3). */
class ShelvesFocusTest {
    @Test
    fun theCollectionsHeadingIsFirst() {
        assertEquals(0, ShelvesFocus.headingIndex(RememberedShelfKind.COLLECTION, collectionTiles = 7))
    }

    @Test
    fun theListsHeadingFollowsTheCollectionTiles() {
        assertEquals(1 + 3, ShelvesFocus.headingIndex(RememberedShelfKind.READING_LIST, collectionTiles = 3))
    }

    @Test
    fun anEmptyCollectionsSectionStillHoldsItsNewCollectionButton() {
        assertEquals(1 + 1, ShelvesFocus.headingIndex(RememberedShelfKind.READING_LIST, collectionTiles = 0))
    }

    @Test
    fun eachHomeShelvesHeadingCarriesItsOwnKind() {
        val text = java.io.File("src/main/kotlin/app/storyarc/feature/library/HomeScreen.kt").readText()
        assertEquals(1, Regex("""onShowAllShelves\(RememberedShelfKind\.COLLECTION\)""").findAll(text).count())
        assertEquals(1, Regex("""onShowAllShelves\(RememberedShelfKind\.READING_LIST\)""").findAll(text).count())
    }
}
