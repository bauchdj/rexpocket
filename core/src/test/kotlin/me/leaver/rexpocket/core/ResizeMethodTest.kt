package me.leaver.rexpocket.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** Which `resize` sizes a pane, by its block's creator and the server's revision ([resizeMethod]). */
class ResizeMethodTest {
    @Test
    fun theMethodIsTheBlocksCreatorsOnANewerRex() {
        assertEquals("com.superlogical.viewer.resize", resizeMethod(64, "com.superlogical.viewer"))
        assertEquals("com.superlogical.fs.resize", resizeMethod(64, "com.superlogical.fs"))
        assertEquals(TERMINAL_RESIZE, resizeMethod(64, "com.superlogical.terminal"))
        assertEquals(TERMINAL_RESIZE, resizeMethod(TERMINAL_PANES_API_REVISION + 1, "com.superlogical.terminal"))
        assertEquals("a block that names no creator", TERMINAL_RESIZE, resizeMethod(64, null))
    }

    @Test
    fun aRexUpTo101KeepsTheTerminalsResize() {
        for (revision in listOf(0, ScriptedRex.API_REVISION, TERMINAL_PANES_API_REVISION)) {
            assertEquals("revision $revision", TERMINAL_RESIZE, resizeMethod(revision, "com.superlogical.viewer"))
            assertEquals("revision $revision", TERMINAL_RESIZE, resizeMethod(revision, "com.superlogical.terminal"))
        }
    }
}
