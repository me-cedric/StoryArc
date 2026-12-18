package app.storyarc.core.model

import org.junit.Assert.assertEquals
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** `comic-reader` / *Panel-by-panel view*, the stepping rules. iOS's `PanelWalkTests` is the same. */
class PanelWalkTest {

    @Test
    fun `under two panels the walk is inert`() {
        listOf(0, 1).forEach {
            val walk = PanelWalk.opening(it, forward = true)
            assertNull(walk.next())
            assertNull(walk.previous())
        }
    }

    @Test
    fun `forward visits each panel and then hands the turn to the page`() {
        var walk = PanelWalk.opening(3, forward = true)
        assertEquals(0, walk.index)
        walk = walk.next()!!
        assertEquals(1, walk.index)
        walk = walk.next()!!
        assertEquals(2, walk.index)
        assertNull(walk.next())
    }

    @Test
    fun `back visits each panel and then hands the turn to the page`() {
        var walk = PanelWalk.opening(3, forward = false)
        assertEquals(2, walk.index)
        walk = walk.previous()!!
        walk = walk.previous()!!
        assertEquals(0, walk.index)
        assertNull(walk.previous())
    }
}

/** The setting is off by default, and an older stored file reads off. iOS's `PanelSettingTests` is the same. */
class PanelSettingTest {
    @Test
    fun `the setting is off by default and an older stored file reads off`() {
        assertFalse(AppSettings.Defaults.panelByPanel)
        val older = Json.decodeFromString(AppSettings.serializer(), "{}")
        assertFalse(older.panelByPanel)
    }
}
