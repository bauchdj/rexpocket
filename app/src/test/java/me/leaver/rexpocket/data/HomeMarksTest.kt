package me.leaver.rexpocket.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** The seen marks are kept as one JSON object, host/block to the mark; its shape does not change. */
class HomeMarksTest {
    @Test
    fun marksRoundTripAsOneJsonObject() {
        val marks = mapOf(HomeMarks.key("h1", "block:a") to "done\u0000\u0000built")
        assertEquals(marks, decodeMarks(encodeMarks(marks)))
    }

    @Test
    fun noMarksOrUnreadableOnesAreNone() {
        assertEquals(emptyMap<String, String>(), decodeMarks(null))
        assertEquals(emptyMap<String, String>(), decodeMarks("not json"))
    }

    @Test
    fun pruningDropsOnlyTheHostsPanesThatAreGone() {
        val marks = mapOf(
            HomeMarks.key("h1", "a") to "m1",
            HomeMarks.key("h1", "b") to "m2",
            HomeMarks.key("h2", "b") to "m3",
        )
        assertEquals(
            mapOf(HomeMarks.key("h1", "a") to "m1", HomeMarks.key("h2", "b") to "m3"),
            prunedMarks(marks, "h1") { it == "a" },
        )
    }
}
