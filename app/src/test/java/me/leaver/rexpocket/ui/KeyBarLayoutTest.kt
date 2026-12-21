package me.leaver.rexpocket.ui

import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.core.BarKey
import me.leaver.rexpocket.core.DeskKey
import me.leaver.rexpocket.core.KeyArrangement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How the key bar shares its width (keyBarWidths) between the key pill and the right pill. The
 * numbers are for 48 dp keys, 4 dp inside each pill and 8 dp between them, with 24 dp of margins
 * off the screen; the bar's own keys are a little smaller, which the last test covers. 10 keys is a
 * key pill a little longer than the default one.
 */
class KeyBarLayoutTest {
    private fun bar(screen: Float, keys: Int = 10, restKeys: Int = 3, key: Float = 48f, gap: Float = 8f) =
        keyBarWidths(screen - 24f, keys, restKeys, key, 4f, gap)

    /** What the key pill shows of the key past its last whole one: its keys start after a 4 dp pad. */
    private fun KeyBarWidths.keyHint(key: Float = 48f) = (keys - 4f) % key

    /** What the right pill shows of its third key, past its pad and its first two keys. */
    private fun KeyBarWidths.lastShown(key: Float = 48f) = rest - (2 * key + 4f)

    @Test
    fun aLandscapePhoneShowsEveryKeyAndTheRightPillWhole() {
        val w = bar(891f)
        assertTrue(w.restWhole)
        assertEquals(152f, w.rest)
        assertTrue(w.keys >= 10 * 48f + 8f)
    }

    @Test
    fun aPortraitPhoneWithRoomShowsTheRightPillWholeAndAHalfKeyHint() {
        // 411 dp: the key pill shows 4 keys and 31 dp of the fifth.
        val w = bar(411f)
        assertTrue(w.restWhole)
        assertEquals(152f, w.rest)
        assertEquals(227f, w.keys)
        assertEquals(31f, w.keyHint())
        // 360 dp: 3 keys and half the fourth, the right pill still whole.
        val small = bar(360f)
        assertTrue(small.restWhole)
        assertEquals(176f, small.keys)
    }

    @Test
    fun whenTheKeyPillWouldShowNoHintTheRightPillsLastKeyGivesWay() {
        // 393 dp: whole, the key pill would show only 13 dp past its 4th key; it takes 7 dp more
        // and the last key of the right pill shows 45 dp of its 48.
        val w = bar(393f)
        assertFalse(w.restWhole)
        assertEquals(20f, w.keyHint())
        assertEquals(145f, w.rest)
        assertEquals(45f, w.lastShown())
        // 426 dp: whole, the 5th key would show 46 dp, all but a sliver; the key pill takes a part
        // of the 6th instead, and the last key of the right pill shows 30 dp.
        val wide = bar(426f)
        assertFalse(wide.restWhole)
        assertEquals(20f, wide.keyHint())
        assertEquals(130f, wide.rest)
        assertEquals(30f, wide.lastShown())
    }

    @Test
    fun atEveryWidthBothPillsShowTheirHintAndFillTheBar() {
        // Up to 40: the bar's own keys, and many added from Fn and the catalogue. With the keys the
        // bar draws (44 dp, 6 dp between the pills) as with 48 dp ones.
        for ((key, gap) in listOf(48f to 8f, 44f to 6f)) {
            for (keys in (8..40)) {
                var screen = 300f
                while (screen <= 1400f) {
                    val w = bar(screen, keys, key = key, gap = gap)
                    val room = screen - 24f - gap
                    assertEquals("$screen", room, w.keys + w.rest, 0.01f)
                    val everything = keys * key + 8f + (3 * key + 8f) <= room
                    if (everything) {
                        assertTrue("$screen", w.restWhole)
                    } else {
                        assertTrue("$screen: key hint ${w.keyHint(key)}", w.keyHint(key) in PEEK_MIN..PEEK_MAX)
                        val shown = w.lastShown(key)
                        if (w.restWhole) {
                            assertEquals("$screen", 3 * key + 8f, w.rest)
                        } else {
                            assertTrue("$screen: right pill hint $shown", shown > PEEK_MIN && shown < key + 4f)
                        }
                    }
                    screen += 0.5f
                }
            }
        }
    }

    @Test
    fun aSmallPillOfFewerKeysStaysWholeAndTheKeyPillStillHints() {
        // The resize key hidden: the stick and the keyboard key, never scrolled away.
        val w = bar(393f, restKeys = 2)
        assertEquals(104f, w.rest)
        assertTrue(w.keyHint() in PEEK_MIN..PEEK_MAX)
        assertTrue(w.restWhole)
        // Only the keyboard key left there.
        val one = bar(411f, restKeys = 1)
        assertEquals(56f, one.rest)
        assertTrue(one.keyHint() in PEEK_MIN..PEEK_MAX)
    }

    @Test
    fun aKeyPillWithNoKeysLeavesTheSmallPillWhole() {
        val w = bar(360f, keys = 0)
        assertTrue(w.restWhole)
        assertEquals(152f, w.rest)
    }

    @Test
    fun fnsPanelByDefaultHasTheRowsItAlwaysHad() {
        val rows = panelRows(KeyArrangement().group(BarKey.FN_GROUP)!!.keys)
        assertEquals(listOf(6, 6, 6, 7), rows.map { it.keys.size })
        assertEquals(listOf(6, 6, 6, 7), rows.map { it.slots })
        assertEquals(BarKey.Desk(DeskKey.F1), rows[1].keys.first())
        assertEquals(BarKey.Desk(DeskKey.F7), rows[2].keys.first())
        assertEquals("|~`\\/-_".toList(), rows[3].keys.map { if (it == BarKey.Slash) '/' else (it as BarKey.Typed).char })
    }

    @Test
    fun panelRowsFlowInTheOrderGiven() {
        val f = DeskKey.entries.map { BarKey.Desk(it) }
        // A wide key among symbols makes their row one of six; a short last row keeps the keys' width.
        val rows = panelRows(listOf(BarKey.Typed('q'), BarKey.Typed(':')) + f.take(5) + BarKey.Arrow("arrow_up"))
        assertEquals(listOf(6, 2), rows.map { it.keys.size })
        assertEquals(listOf(6, 6), rows.map { it.slots })
        val narrow = panelRows("abcdefghij".map { BarKey.Typed(it) })
        assertEquals(listOf(7, 3), narrow.map { it.keys.size })
        assertEquals(listOf(7, 7), narrow.map { it.slots })
        assertEquals(emptyList<PanelRow>(), panelRows(emptyList()))
    }
}

/**
 * How the bar shares its width (keyBarSplit) between its three pills, with the bar's own 44 dp keys,
 * 4 dp inside each pill and 6 dp between them. Any key may sit on any pill, so any pill may be
 * empty or long.
 */
class KeyBarSplitTest {
    private fun split(width: Float, left: Int = 2, keys: Int = 15, rest: Int = 3) = keyBarSplit(width, left, keys, rest, 44f, 4f, 6f)

    @Test
    fun theDefaultBarIsLaidOutAsItAlwaysWas() {
        for (width in listOf(340f, 391f, 500f, 800f)) {
            val s = split(width)
            assertEquals(96f, s.left)
            assertTrue(s.leftWhole)
            val before = keyBarWidths(width - 96f - 6f, 15, 3, 44f, 4f, 6f)
            assertEquals("at $width", before.rest, s.rest)
            assertEquals("at $width", before.restWhole, s.restWhole)
        }
    }

    @Test
    fun anEmptyLeftPillGivesItsRoomToTheOthers() {
        val s = split(391f, left = 0)
        assertEquals(0f, s.left)
        assertEquals(keyBarWidths(391f, 15, 3, 44f, 4f, 6f).rest, s.rest)
    }

    @Test
    fun aLongLeftPillScrollsPastItsShareEndingOnAHint() {
        val s = split(391f, left = 8)
        assertFalse(s.leftWhole)
        assertTrue(s.left <= 391f * LEFT_SHARE)
        assertEquals(PEEK_SET, (s.left - 4f) % 44f, 0.01f)
    }

    @Test
    fun withoutAKeyPillTheRightPillIsWholeWhereItFits() {
        assertEquals(140f, split(391f, keys = 0).rest)
        assertTrue(split(391f, keys = 0).restWhole)
        val long = split(391f, keys = 0, rest = 12)
        assertFalse(long.restWhole)
        assertTrue(long.rest <= 391f - 96f - 12f)
        assertEquals(PEEK_SET, (long.rest - 4f) % 44f, 0.01f)
    }

    @Test
    fun anEmptyRightPillTakesNothing() {
        val s = split(391f, rest = 0)
        assertEquals(0f, s.rest)
        assertTrue(s.restWhole)
    }

    @Test
    fun aLongRightPillBesideTheKeyPillScrollsPastHalfOfWhatIsLeft() {
        val s = split(391f, rest = 7)
        assertFalse(s.restWhole)
        assertTrue(s.rest <= (391f - 96f - 12f) * REST_SHARE)
        assertEquals(PEEK_SET, (s.rest - 4f) % 44f, 0.01f)
    }
}

/** A group's panel is as wide as six keys, and no wider than the window leaves room for. */
class PanelWidthTest {
    @Test
    fun theWidthCapsAtMaximumAndShrinksForNarrowWindows() {
        assertEquals(PANEL_WIDTH, panelWidth(420.dp))
        assertEquals(PANEL_WIDTH, panelWidth(360.dp))
        assertEquals(296.dp, panelWidth(320.dp))
        assertEquals(0.dp, panelWidth(20.dp))
    }
}
