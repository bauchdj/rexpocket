package me.leaver.rexpocket.ui

import me.leaver.rexpocket.core.AppTextSize
import me.leaver.rexpocket.core.AppTheme
import me.leaver.rexpocket.core.TerminalColors
import me.leaver.rexpocket.data.DesignMode
import me.leaver.rexpocket.data.TerminalThemePreset
import me.leaver.rexpocket.data.TextSize
import org.junit.Assert.assertEquals
import org.junit.Test

/** The backup's appearance names against this build's own settings. */
class SettingsBackupMappingTest {
    @Test
    fun theAppDesignAndTextSizeMapOneToOne() {
        for (d in DesignMode.entries) assertEquals(d, d.toBackup().toDesign())
        for (t in TextSize.entries) assertEquals(t, t.toBackup().toTextSize())
        assertEquals(AppTheme.entries.size, DesignMode.entries.size)
        assertEquals(AppTextSize.entries.size, TextSize.entries.size)
    }

    @Test
    fun theTerminalColoursAreThemesHere() {
        assertEquals(TerminalColors.MatchApp, TerminalThemePreset.Auto.toBackup())
        assertEquals(TerminalColors.Light, TerminalThemePreset.MerinoLight.toBackup())
        assertEquals(TerminalColors.Light, TerminalThemePreset.SolarizedLight.toBackup())
        for (dark in listOf(TerminalThemePreset.SlateDark, TerminalThemePreset.PureBlack, TerminalThemePreset.TokyoNight, TerminalThemePreset.CatppuccinMocha)) {
            assertEquals(TerminalColors.Dark, dark.toBackup())
        }
        // Each name a file can hold lands on a theme that reads back as the same name.
        for (c in TerminalColors.entries) assertEquals(c, c.toPreset().toBackup())
    }
}
