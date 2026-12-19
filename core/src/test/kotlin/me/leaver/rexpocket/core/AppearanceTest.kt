package me.leaver.rexpocket.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceTest {
    @Test
    fun theTerminalFollowsTheAppUnlessToldOtherwise() {
        assertEquals(true, TerminalColors.MatchApp.isDark(appDark = true))
        assertEquals(false, TerminalColors.MatchApp.isDark(appDark = false))
        assertEquals(true, TerminalColors.Dark.isDark(appDark = false))
        assertEquals(false, TerminalColors.Light.isDark(appDark = true))
    }

    @Test
    fun storedNamesReadBackAndAnythingElseIsTheOldBehaviour() {
        for (colors in TerminalColors.entries) assertEquals(colors, TerminalColors.fromPref(colors.pref))
        assertEquals(listOf("app", "dark", "light"), TerminalColors.entries.map { it.pref })
        assertEquals(TerminalColors.MatchApp, TerminalColors.fromPref(null))
        assertEquals(TerminalColors.MatchApp, TerminalColors.fromPref("desk"))
    }
}
