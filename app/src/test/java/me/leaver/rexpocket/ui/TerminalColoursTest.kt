package me.leaver.rexpocket.ui

import androidx.compose.ui.graphics.toArgb
import me.leaver.rexpocket.core.TerminalColors
import me.leaver.rexpocket.data.TerminalThemePreset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pane's default colours, which Settings › Themes › Terminal colours can set apart from the
 * app's: a dark pane in a light app and the other way round, with the rest of the app unchanged.
 */
class TerminalColoursTest {
    private val nightPage = 0xFF0A0A0B.toInt()
    private val nightInk = 0xFFF2F2F7.toInt()
    private val dayPaper = 0xFFFFFFFF.toInt()
    private val dayInk = 0xFF1C1C1E.toInt()

    @After
    fun backToTheDay() = Colors.use(dark = false)

    @Test
    fun theTerminalMatchesTheAppUnlessToldOtherwise() {
        Colors.use(dark = false)
        assertEquals(dayPaper, terminalTheme().background)
        assertEquals(dayInk, terminalTheme().foreground)
        Colors.use(dark = true)
        assertEquals(nightPage, terminalTheme().background)
        assertEquals(nightInk, terminalTheme().foreground)
    }

    @Test
    fun aDarkTerminalInALightAppLeavesTheAppLight() {
        Colors.use(dark = false, colors = TerminalColors.Dark)
        assertEquals(nightPage, terminalTheme().background)
        assertEquals(nightInk, terminalTheme().foreground)
        assertEquals(nightPage, Colors.pane.toArgb())
        // The app's own paper and ink are still the day's.
        assertEquals(false, Colors.isDark)
        assertEquals(dayPaper, Colors.terminal.toArgb())
        assertEquals(dayInk, Colors.ink.toArgb())
    }

    @Test
    fun aLightTerminalInADarkAppLeavesTheAppDark() {
        Colors.use(dark = true, colors = TerminalColors.Light)
        assertEquals(dayPaper, terminalTheme().background)
        assertEquals(dayInk, terminalTheme().foreground)
        assertEquals(true, Colors.isDark)
        assertEquals(nightPage, Colors.terminal.toArgb())
        assertEquals(nightInk, Colors.ink.toArgb())
    }

    @Test
    fun theWordsOnThePaneAreReadableOnIt() {
        Colors.use(dark = false, colors = TerminalColors.Dark)
        val onDark = Colors.paneMuted
        Colors.use(dark = true, colors = TerminalColors.Light)
        val onLight = Colors.paneMuted
        assertNotEquals(onDark, onLight)
        Colors.use(dark = true)
        assertEquals(onDark, Colors.paneMuted)
        Colors.use(dark = false)
        assertEquals(onLight, Colors.paneMuted)
    }

    @Test
    fun aPresetIsTheTerminalsOwnUntilTheTerminalIsToldOtherwise() {
        val tokyo = TerminalThemePreset.TokyoNight.colors(dark = true)
        Colors.use(dark = false, preset = TerminalThemePreset.TokyoNight)
        assertEquals(tokyo.background.toArgb(), terminalTheme().background)
        assertEquals(tokyo.foreground.toArgb(), terminalTheme().foreground)

        Colors.use(dark = false, preset = TerminalThemePreset.TokyoNight, colors = TerminalColors.Light)
        assertEquals(dayPaper, terminalTheme().background)
        assertEquals(dayInk, terminalTheme().foreground)

        Colors.use(dark = false, preset = TerminalThemePreset.MerinoLight, colors = TerminalColors.Dark)
        assertEquals(nightPage, terminalTheme().background)
    }

    @Test
    fun aPresetsAnsiPaletteGoesWithItsColoursNotWithAnotherAppearance() {
        Colors.use(dark = true, preset = TerminalThemePreset.CatppuccinMocha)
        assertEquals(16, terminalTheme().palette.size)
        Colors.use(dark = true, preset = TerminalThemePreset.CatppuccinMocha, colors = TerminalColors.Dark)
        assertTrue(terminalTheme().palette.isEmpty())
    }
}
