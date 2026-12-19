package me.leaver.rexpocket.ui

import me.leaver.rexpocket.core.AppShortcut
import me.leaver.rexpocket.core.SHORTCUT_KEYS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words the help sheet and Android's shortcuts helper use for the screen's keys. */
class ShortcutsTest {
    @Test
    fun `every shortcut has a label of its own`() {
        val labels = AppShortcut.entries.map(::shortcutLabel)
        assertTrue(labels.all { it != 0 })
        assertEquals(labels.size, labels.toSet().size)
    }

    @Test
    fun `every shortcut is listed under at least one key`() {
        for ((shortcut, keys) in SHORTCUT_KEYS) assertTrue("$shortcut", keys.isNotEmpty())
    }
}
