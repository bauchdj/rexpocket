package me.leaver.rexpocket.ui

import kotlin.math.floor
import me.leaver.rexpocket.core.BarKey

// How the key bar's width is shared between its three pills. Pure, in dp, so it is tested on the JVM.

/**
 * The left and right pills' widths, in dp, and whether each shows all its keys whole; the key pill
 * takes what they leave.
 */
internal data class KeyBarSplit(val left: Float, val leftWhole: Boolean, val rest: Float, val restWhole: Boolean)

/**
 * Shares the bar's [width] dp between the left pill of [left] keys, the key pill of [keys] and the
 * right pill of [rest]; a pill of none is not drawn. Each key is [key] dp, each pill has [pad] dp
 * inside both ends, and [gap] dp lies between pills. Any key may sit on any pill, so a small pill
 * may be given many:
 *
 * - The left pill shows whole up to [LEFT_SHARE] of the bar. Past that it scrolls, its last key
 *   showing [PEEK_SET] dp at its edge as the hint that more follow.
 * - Without a key pill, the right pill keeps the right, whole where it fits, else as the left.
 * - Beside one, the right pill scrolls the same way once it would take more than [REST_SHARE] of
 *   what the left pill leaves, and more than its three keys by default take; up to that the two
 *   share it as [keyBarWidths] says, so the bar as it comes is laid out as it always was.
 */
internal fun keyBarSplit(width: Float, left: Int, keys: Int, rest: Int, key: Float, pad: Float, gap: Float): KeyBarSplit {
    fun full(n: Int) = n * key + 2 * pad
    // A scrolling pill no wider than [cap], ending on a hint of its next key.
    fun capped(cap: Float) = pad + floor(((cap - pad - PEEK_SET) / key).coerceAtLeast(0f)) * key + PEEK_SET
    val leftWhole = left == 0 || full(left) <= width * LEFT_SHARE
    val leftWidth = if (left == 0) 0f else if (leftWhole) full(left) else capped(width * LEFT_SHARE)
    // What the key pill and the right pill have between them, the gap before them included.
    val after = (width - if (left == 0) 0f else leftWidth + gap).coerceAtLeast(0f)
    if (rest == 0) return KeyBarSplit(leftWidth, leftWhole, 0f, true)
    if (keys == 0) {
        val room = (after - gap).coerceAtLeast(0f)
        return if (full(rest) <= room) KeyBarSplit(leftWidth, leftWhole, full(rest), true) else KeyBarSplit(leftWidth, leftWhole, capped(room), false)
    }
    val cap = maxOf((after - gap).coerceAtLeast(0f) * REST_SHARE, full(3))
    if (full(rest) > cap) return KeyBarSplit(leftWidth, leftWhole, capped(cap), false)
    val widths = keyBarWidths(after, keys, rest, key, pad, gap)
    return KeyBarSplit(leftWidth, leftWhole, widths.rest, widths.restWhole)
}

/** The most of the bar the left pill takes before it scrolls. */
internal const val LEFT_SHARE = 0.45f

/** The most of what the left pill leaves that the right pill takes beside the key pill before it scrolls. */
internal const val REST_SHARE = 0.5f

/** The key pill's and the right pill's widths, in dp, and whether the right pill shows all its keys whole. */
internal data class KeyBarWidths(val keys: Float, val rest: Float, val restWhole: Boolean)

/**
 * Shares [width] dp (what the key pill and the right pill have between them) between the wide key
 * pill of [keys] keys and the small pill of [restKeys]: by default the arrow stick, the keyboard key
 * and the resize key, in the person's order, some perhaps hidden. Each key is [key] dp, each pill has
 * [pad] dp inside both ends, and [gap] dp lies between them.
 *
 * 1. Everything fits: the small pill shows all its keys whole, and the key pill takes the rest.
 *    Nothing scrolls. (Landscape, a tablet.)
 * 2. Otherwise the key pill scrolls, so the last key it shows must show only in part, the hint that
 *    more follow: [PEEK_MIN] to [PEEK_MAX] of it, under the pill's fade. The small pill stays whole
 *    beside it, and if the hint falls in that band its last key shows whole.
 * 3. When it does not, a small pill of three keys gives up just enough of its last key for the key
 *    pill's hint to be [PEEK_SET] - a sliver more of the same key, or a sliver of the next. That key
 *    then shows in part, its own hint, and the bands are chosen so that is never under [PEEK_MIN] of
 *    it. A small pill of one or two keys stays whole, keeping its keys in reach without a swipe; the
 *    key pill shrinks to that hint instead, and the gap takes what it gave up.
 *
 * Only the width and the set of keys decide it, never what is typed or whether the keyboard is up,
 * so the bar does not move while the person types; it changes on a rotation or a settings change.
 */
internal fun keyBarWidths(
    width: Float,
    keys: Int,
    restKeys: Int,
    key: Float,
    pad: Float,
    gap: Float,
): KeyBarWidths {
    val room = (width - gap).coerceAtLeast(0f)
    val restFull = restKeys * key + 2 * pad
    // 1. All of it fits.
    if (keys * key + 2 * pad + restFull <= room) return KeyBarWidths(room - restFull, restFull, true)

    // 2. The small pill whole: what the key pill shows past its last whole key. A pill's keys scroll
    // with its padding, so at rest only the leading pad is in the way; the keys run on to the edge.
    val beside = (room - restFull - pad).coerceAtLeast(0f)
    val peek = beside - floor(beside / key) * key
    // 3. What the key pill needs to make its hint PEEK_SET: more of the same key, or of the next.
    val give = when {
        peek < PEEK_MIN -> PEEK_SET - peek
        peek > PEEK_MAX -> key + PEEK_SET - peek
        else -> 0f
    }
    if (restKeys < 3) {
        val back = when {
            peek < PEEK_MIN -> peek + key - PEEK_SET
            peek > PEEK_MAX -> peek - PEEK_SET
            else -> 0f
        }
        return KeyBarWidths((room - restFull - back).coerceAtLeast(0f), restFull, true)
    }
    val rest = restFull - give
    return KeyBarWidths((room - rest).coerceAtLeast(0f), rest, give == 0f)
}

/** The least of a key shown as a hint, either pill's: less reads as a gap, not as a key. */
internal const val PEEK_MIN = 18f

/** The most of the key pill's last key shown as a hint: more and it reads as a whole key. */
internal const val PEEK_MAX = 38f

/**
 * The hint the key pill is given when one has to be made. With [PEEK_MIN] and [PEEK_MAX] it leaves
 * the small pill's last key more than [PEEK_MIN] dp of itself (plus the pill's pad, which scrolls
 * with it).
 */
internal const val PEEK_SET = 20f

/** A row of a group's panel: its keys, and how many slots it is cut into, so keys keep one width. */
internal data class PanelRow(val keys: List<BarKey>, val slots: Int)

/**
 * A group's keys in rows, in their order: six to a row, or seven while every key of the row is one
 * narrow character. Fn's keys by default come out as the panel always was: Home to Del, F1 to F6,
 * F7 to F12, and its seven symbols.
 */
internal fun panelRows(keys: List<BarKey>): List<PanelRow> {
    fun slots(row: List<BarKey>) = if (row.all { it.narrow }) PANEL_NARROW else PANEL_WIDE
    val rows = mutableListOf<List<BarKey>>()
    var row = emptyList<BarKey>()
    for (key in keys) {
        val next = row + key
        if (next.size <= slots(next)) {
            row = next
        } else {
            rows += row
            row = listOf(key)
        }
    }
    if (row.isNotEmpty()) rows += row
    return rows.map { PanelRow(it, slots(it)) }
}

private const val PANEL_WIDE = 6
private const val PANEL_NARROW = 7
