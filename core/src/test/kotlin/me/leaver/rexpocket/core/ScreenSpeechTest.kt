package me.leaver.rexpocket.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenSpeechTest {
    @Test
    fun wrappedRowsAreOneLineAndBlankRowsAreNone() {
        val rows = listOf("\$ echo a long  ", "line here   ", "      ", "done", "")
        val lines = screenLines(rows, wrapped = listOf(true, false, false, false, false))
        assertEquals(
            listOf(ScreenLine(0, 1, "\$ echo a long  line here"), ScreenLine(3, 3, "done")),
            lines,
        )
    }

    @Test
    fun aWrapFlagOnTheLastRowStillEndsTheLine() {
        assertEquals(listOf(ScreenLine(0, 1, "abcd")), screenLines(listOf("ab", "cd"), listOf(true, true)))
    }

    /** An announcer that has seen [lines] on screen while it was not listening. */
    private fun listeningWith(lines: List<String>, intervalMs: Long = 0, maxChars: Int = 400): OutputAnnouncer {
        val say = OutputAnnouncer(intervalMs, maxChars)
        say.changed(lines, cursorLine = -1, listen = false)
        return say
    }

    @Test
    fun onlyLinesThatWereNotThereBeforeAreSaid() {
        val say = listeningWith(listOf("\$ ls"), intervalMs = 1000)
        // Output scrolls in under the command; the new prompt holds the cursor and is not said.
        say.changed(listOf("\$ ls", "a.txt", "b.txt", "\$ "), cursorLine = 3, listen = true)
        assertEquals("a.txt\nb.txt", say.take(now = 5_000))
        assertNull(say.take(now = 5_001))
    }

    @Test
    fun aLinePrintedAgainIsNewButOneThatScrolledIsNot() {
        val say = listeningWith(listOf("one", "ok", "\$ "))
        say.changed(listOf("ok", "\$ make", "ok", "\$ "), cursorLine = 3, listen = true)
        assertEquals("\$ make\nok", say.take(now = 1))
    }

    @Test
    fun itSpeaksAtMostOncePerIntervalAndKeepsWhatCameMeanwhile() {
        val say = listeningWith(emptyList(), intervalMs = 1000)
        say.changed(listOf("1"), cursorLine = -1, listen = true)
        assertEquals("1", say.take(now = 10_000))
        say.changed(listOf("1", "2"), cursorLine = -1, listen = true)
        say.changed(listOf("1", "2", "3"), cursorLine = -1, listen = true)
        assertEquals(11_000L, say.dueAt())
        assertNull(say.take(now = 10_500))
        assertEquals("2\n3", say.take(now = 11_000))
        assertNull(say.dueAt())
    }

    @Test
    fun theLineBeingTypedIsHeldBack() {
        val say = listeningWith(listOf("\$ "))
        say.changed(listOf("\$ l"), cursorLine = 0, listen = true)
        say.changed(listOf("\$ ls"), cursorLine = 0, listen = true)
        assertNull(say.take(now = 1))
    }

    @Test
    fun aHeldBackLineIsSaidWhenTheCursorLeavesIt() {
        val say = listeningWith(emptyList())
        // The text arrives first, the newline in a later frame; the cursor then sits on a blank row.
        say.changed(listOf("hello"), cursorLine = 0, listen = true)
        assertNull(say.take(now = 1))
        say.changed(listOf("hello"), cursorLine = -1, listen = true)
        assertEquals("hello", say.take(now = 2))
    }

    @Test
    fun aHeldBackLineIsSaidWhenItScrollsOffTheCursor() {
        val say = listeningWith(emptyList())
        say.changed(listOf("hello"), cursorLine = 0, listen = true)
        say.changed(listOf("hello", "\$ "), cursorLine = 1, listen = true)
        assertEquals("hello", say.take(now = 1))
        assertNull(say.take(now = 2))
    }

    @Test
    fun aFloodIsCutShort() {
        val say = listeningWith(emptyList(), maxChars = 10)
        say.changed(listOf("aaaa", "bbbb", "cccc", "dddd"), cursorLine = -1, listen = true)
        assertEquals("aaaa\nbbbb", say.take(now = 1))
    }

    @Test
    fun nothingIsSaidWhileNotListening() {
        val say = listeningWith(listOf("x"))
        say.changed(listOf("x", "y"), cursorLine = -1, listen = false)
        assertNull(say.take(now = 1))
        // What came meanwhile is not news once listening starts.
        say.changed(listOf("x", "y"), cursorLine = -1, listen = true)
        assertNull(say.take(now = 2))
    }

    @Test
    fun aFrameThatMayNotBeListenedToDropsWhatWasWaiting() {
        val say = listeningWith(listOf("x"))
        say.changed(listOf("x", "y"), cursorLine = -1, listen = true)
        // The same lines again, but the pane is now scrolled back or on the alternate screen.
        say.changed(listOf("x", "y"), cursorLine = -1, listen = false)
        assertNull(say.dueAt())
        assertNull(say.take(now = 1))
    }

    @Test
    fun stopForgetsWhatWasWaiting() {
        val say = listeningWith(listOf("x"))
        say.changed(listOf("x", "y"), cursorLine = -1, listen = true)
        say.stop()
        assertNull(say.take(now = 1))
    }
}
