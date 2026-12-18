package app.storyarc.feature.epubreader

import app.storyarc.core.model.AppSettings
import app.storyarc.core.model.AppearanceMode
import app.storyarc.core.model.ThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the reader's chrome is drawn with.
 *
 * A plain JVM test rather than an instrumented one: [ReaderAppearance] takes the resolved
 * appearance as a value precisely so the rule can be asserted without a device deciding
 * half of it. What a `Configuration` resolves to is `resolved()`'s own contract, pinned in
 * `:core:designsystem`, and what an appearance maps to is `presetMatching`'s, pinned in
 * `:core:model`.
 *
 * The first two cases are the regression. The reflowable reader used to build its chrome
 * with a hardcoded `AppearanceMode.SYSTEM`, which made it the one screen in the app that
 * ignored Settings › Appearance -- and, because a true-black palette outranks Material You
 * in `StoryArcTheme`, the one screen OLED Dark could not reach at all.
 */
class ReaderAppearanceTest {

    private fun of(
        settings: AppSettings,
        device: AppearanceMode = AppearanceMode.LIGHT,
    ) = ReaderAppearance.of(settings, device)

    @Test
    fun `the chrome is drawn with the appearance the reader chose`() {
        listOf(AppearanceMode.LIGHT, AppearanceMode.DARK, AppearanceMode.OLED_DARK)
            .forEach { chosen ->
                assertEquals(chosen, of(AppSettings(appearance = chosen)).chrome)
            }
    }

    @Test
    fun `OLED Dark reaches the chrome even with Material You on`() {
        // Material You on, said rather than inherited: this test is about the flag arriving
        // whatever its value, and the default moved to off on 2026-10-06 when the StoryArc
        // palette became Android's default. A test that reads the default asserts the
        // default, not the wiring it is named for.
        val reader = of(AppSettings(appearance = AppearanceMode.OLED_DARK, useDynamicColor = true))

        // Both halves matter. `StoryArcTheme` gives true black precedence over the
        // wallpaper scheme, so the chrome only turns black if the appearance arrives
        // unaltered -- and the opt-out has to arrive with it or a reader who turned
        // Material You off keeps it inside a book.
        assertTrue(reader.chrome.isTrueBlack)
        assertTrue(reader.useDynamicColor)
        assertEquals(false, of(AppSettings(useDynamicColor = false)).useDynamicColor)
    }

    @Test
    fun `System stays System, so the theme can keep asking the device`() {
        // Handing over the resolved answer instead would freeze the reader in whatever the
        // device was showing when the book opened. `settings-and-about` requires the app to
        // follow when the device switches theme, and a book is not outside the app.
        val reader = of(AppSettings(appearance = AppearanceMode.SYSTEM), device = AppearanceMode.DARK)

        assertEquals(AppearanceMode.SYSTEM, reader.chrome)
    }

    @Test
    fun `no linked preset until the reader asks for one`() {
        // Off by default: appearance and reading theme are separate settings, and a dark
        // chrome around a paper-white page is a preference rather than a mistake.
        assertNull(of(AppSettings(appearance = AppearanceMode.DARK), device = AppearanceMode.DARK).linkedPreset)
    }

    @Test
    fun `a linked preset follows the device rather than the literal choice`() {
        val settings = AppSettings(
            appearance = AppearanceMode.SYSTEM,
            linkReadingThemeToAppearance = true,
        )

        assertEquals(ThemePreset.QUIET, of(settings, device = AppearanceMode.DARK).linkedPreset)
        assertEquals(ThemePreset.PAPER, of(settings, device = AppearanceMode.LIGHT).linkedPreset)
    }

    @Test
    fun `a linked preset resolves to the reader's own stored pair`() {
        // `ebook-reader` / *Theme follows appearance*: the switch lands on "the light and
        // dark reading themes the reader chose as their pair, not to an arbitrary default".
        val settings = AppSettings(
            appearance = AppearanceMode.SYSTEM,
            linkReadingThemeToAppearance = true,
            lightReadingTheme = ThemePreset.FOCUS,
            darkReadingTheme = ThemePreset.CALM,
        )

        assertEquals(ThemePreset.CALM, of(settings, device = AppearanceMode.DARK).linkedPreset)
        assertEquals(ThemePreset.FOCUS, of(settings, device = AppearanceMode.LIGHT).linkedPreset)
    }

    @Test
    fun `OLED Dark blackens the chrome and stops short of the reading surface`() {
        val settings = AppSettings(
            appearance = AppearanceMode.OLED_DARK,
            linkReadingThemeToAppearance = true,
        )

        val reader = of(settings, device = AppearanceMode.OLED_DARK)

        // `settings-and-about` writes both halves as one sentence: "honoured where it helps
        // and explained where it does not". Honoured is the chrome going true black. Quiet
        // rather than anything darker is the other half, and the Appearance screen is where
        // it gets explained -- pure black smears on OLED during a page turn.
        assertTrue(reader.chrome.isTrueBlack)
        assertEquals(ThemePreset.QUIET, reader.linkedPreset)

        // Named for the colour, and only the colour. OLED Dark does reach the page by one
        // other route -- it withdraws Natural, and Natural's grain with it -- which is the
        // rule the whole app follows and is pinned in `ReaderNaturalGrainTest`. This test
        // used to be called "does not darken the page", which read as a promise that nothing
        // on the page moved at all.
    }

    @Test
    fun `the e-ink setting puts Bold in force, and off leaves the shelf's own theme`() {
        assertEquals(ThemePreset.BOLD, of(AppSettings(eInkReading = true)).linkedPreset)
        assertTrue(of(AppSettings(eInkReading = true)).eInk)
        assertNull(of(AppSettings()).linkedPreset)
    }
}
