package me.leaver.rexpocket.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The palette's commands are rebuilt from live sessions and tabs while it is open, so the
 * selection follows its command and never points past the end of the list.
 */
class CommandPaletteSelectionTest {
    private val keys = listOf("a", "b", "c", "d")

    @Test
    fun `nothing selected starts on the first row`() {
        assertEquals(0, selectedIndex(keys, null))
    }

    @Test
    fun `the selection moves with its command when rows come and go above it`() {
        assertEquals(2, selectedIndex(keys, "c"))
        assertEquals(1, selectedIndex(listOf("a", "c", "d"), "c"))
        assertEquals(3, selectedIndex(listOf("x", "a", "b", "c"), "c"))
    }

    @Test
    fun `a selected command that went away falls back to the first row`() {
        assertEquals(0, selectedIndex(listOf("a", "b"), "d"))
        assertEquals(0, selectedIndex(emptyList<String>(), "d"))
    }

    @Test
    fun `a list that shrank never leaves the selection past the end`() {
        val shrunk = listOf("a", "b")
        val selected = moveSelection(keys, "c", 1)
        assertEquals("d", selected)
        assertEquals(0, selectedIndex(shrunk, selected))
        assertEquals("b", moveSelection(shrunk, selected, 1))
    }

    @Test
    fun `arrows stop at the ends`() {
        assertEquals("a", moveSelection(keys, "a", -1))
        assertEquals("d", moveSelection(keys, "d", 1))
        assertEquals("b", moveSelection(keys, null, 1))
        assertNull(moveSelection(emptyList<String>(), null, 1))
    }

    @Test
    fun `rows with the same title can each be selected`() {
        val tabs = distinctKeys(listOf("zsh", "zsh", "vim"))
        var selected = moveSelection(tabs, null, 1)
        assertEquals(1, selectedIndex(tabs, selected))
        selected = moveSelection(tabs, selected, 1)
        assertEquals(2, selectedIndex(tabs, selected))
        selected = moveSelection(tabs, selected, -1)
        assertEquals(1, selectedIndex(tabs, selected))
    }
}
