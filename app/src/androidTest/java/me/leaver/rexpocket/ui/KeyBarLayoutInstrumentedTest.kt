package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.BarKey
import me.leaver.rexpocket.core.KeyArrangement
import me.leaver.rexpocket.core.KeyModifiers
import me.leaver.rexpocket.core.Pill
import me.leaver.rexpocket.data.DesignMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The key bar laid out on a device at a phone's widths, with the keys it comes with: the right
 * pill's last key (the resize switch) whole where there is room, and in part where there is not,
 * and the key pill showing part of a key past its edge either way, the hint that more follow.
 */
@RunWith(AndroidJUnit4::class)
class KeyBarLayoutInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** The bar as wide as a screen of [screenDp], whatever the emulator's own width, with [arrangement]'s keys. */
    private fun show(screenDp: Int, arrangement: KeyArrangement = KeyArrangement()) {
        compose.setContent {
            RexTheme(DesignMode.Light) {
                Box(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).requiredWidth(screenDp.dp)) {
                    KeyBar(
                        mods = KeyModifiers(),
                        busy = false,
                        imeUp = false,
                        onMod = {},
                        onKey = { _, _ -> },
                        onDeskKey = {},
                        onNewLine = {},
                        onPaste = {},
                        onAttach = {},
                        attachReady = true,
                        onKeyboard = {},
                        arrangement = arrangement,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private val Float.px get() = this * compose.activity.resources.displayMetrics.density

    /** Where a node is laid out, unclipped: a scrolled-off key, or a bar wider than the screen. */
    private fun SemanticsNode.rect() =
        Rect(positionInRoot.x, positionInRoot.y, positionInRoot.x + size.width, positionInRoot.y + size.height)

    private fun SemanticsNodeInteraction.rect() = fetchSemanticsNode().rect()

    private fun pill(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).rect()

    /** The right pill's last key, by default the resize switch (off, as the bar here has it). */
    private fun lastRestKey() = compose
        .onNodeWithContentDescription(compose.activity.getString(R.string.terminal_resize_keyboard_off), useUnmergedTree = true)
        .rect()

    private fun keyPillKeys() = compose
        .onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(KEY_PILL_TAG)), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .map { it.rect() }

    /** True when [key] crosses [edge] with at least most of [PEEK_MIN] of it inside. */
    private fun crosses(key: Rect, edge: Float) = key.left < edge - (PEEK_MIN - 2f).px && key.right > edge + 1f.px

    private fun keyPillHints(): Boolean {
        val edge = pill(KEY_PILL_TAG).right
        return keyPillKeys().any { crosses(it, edge) }
    }

    // Widths are those of keyBarWidths after the left pill's 102 dp and the bar's 20 dp of margins:
    // the key pill and the right pill share what is left, between a screen's width less 122 dp.

    @Test
    fun aRoomyPortraitPhoneShowsTheRightPillWholeAndTheKeyPillHints() {
        // 432 dp: the key pill shows three keys and 28 dp of the fourth, a hint, so the right pill is whole.
        show(432)
        val rest = pill(REST_PILL_TAG)
        val key = lastRestKey()
        assertTrue("resize key $key in pill $rest", key.right <= rest.right + 1f)
        assertTrue("the key pill shows part of a further key", keyPillHints())
    }

    @Test
    fun aTighterPortraitPhoneHintsInBothPills() {
        // 411 dp: whole, the key pill would show 7 dp of its fourth key; it takes 13 dp more from the right pill.
        show(411)
        val rest = pill(REST_PILL_TAG)
        val key = lastRestKey()
        assertTrue("resize key $key crosses pill $rest", crosses(key, rest.right))
        assertTrue("the key pill shows part of a further key", keyPillHints())
    }

    @Test
    fun landscapeShowsEveryKeyWhole() {
        show(891)
        val rest = pill(REST_PILL_TAG)
        assertTrue(lastRestKey().right <= rest.right + 1f)
        val keys = pill(KEY_PILL_TAG)
        val last = keyPillKeys().maxOf { it.right }
        assertTrue("last key ends at $last in pill ${keys.right}", last <= keys.right + 1f)
    }

    private fun pillCount(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun key(description: Int) = compose.onNodeWithContentDescription(compose.activity.getString(description), useUnmergedTree = true).rect()

    @Test
    fun withTheLeftPillEmptyThePaletteSitsInTheKeyPillAtTheBarsEdge() {
        show(411, KeyArrangement().add(BarKey.CommandPalette, Pill.Keys).moveTo(BarKey.CommandPalette, 0).remove(BarKey.ComposeInput))
        assertEquals("no left pill", 0, pillCount(LEFT_PILL_TAG))
        val keys = pill(KEY_PILL_TAG)
        assertEquals("the key pill starts at the bar's margin", 10f.px, keys.left, 1f)
        val palette = key(R.string.command_palette)
        assertTrue("palette $palette in the key pill $keys", palette.left >= keys.left && palette.right <= keys.right)
    }

    @Test
    fun theKeyboardKeyMovedToTheLeftPillIsDrawnThere() {
        show(411, KeyArrangement().add(BarKey.Keyboard, Pill.Left))
        val left = pill(LEFT_PILL_TAG)
        val keyboard = key(R.string.key_keyboard)
        assertTrue("keyboard $keyboard in the left pill $left", keyboard.left >= left.left && keyboard.right <= left.right + 1f)
        assertTrue("the right pill keeps its last key whole", lastRestKey().right <= pill(REST_PILL_TAG).right + 1f)
    }

    @Test
    fun withoutAKeyPillTheRightPillKeepsTheRight() {
        val bare = KeyArrangement().keys.fold(KeyArrangement()) { a, k -> a.remove(k) }
        show(411, bare)
        assertEquals("no key pill", 0, pillCount(KEY_PILL_TAG))
        val rest = pill(REST_PILL_TAG)
        assertEquals("at the bar's right margin", (411f - 10f).px, rest.right, 1f)
    }
}
