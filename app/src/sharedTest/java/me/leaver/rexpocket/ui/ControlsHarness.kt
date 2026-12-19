package me.leaver.rexpocket.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.DeskKey
import me.leaver.rexpocket.core.KeyEvent
import me.leaver.rexpocket.core.KeyModifiers
import me.leaver.rexpocket.data.DesignMode

// What the settings screen tests drive: the app's own Settings sheet, opened from the home as a tap
// on its button does (the button is there once a host is saved), on the app's own view model and
// store, so that what a row shows and what it stores are the real ones.

/** Opens Settings from the home. */
internal fun AppRule.openSettings() {
    onNodeWithContentDescription(activity.getString(R.string.settings)).performClick()
    waitForIdle()
}

/** The sheet row labelled [label]. */
internal fun AppRule.row(label: String): SemanticsNodeInteraction =
    onNode(hasText(label) and hasClickAction())

/** Taps the sheet row labelled [label], which opens its page or does what it says. */
internal fun AppRule.tapRow(label: String) {
    row(label).performClick()
    waitForIdle()
}

/** The option called [option] in the picker that is open: its radio row, words and description in one node. */
internal fun AppRule.pickerOption(option: String): SemanticsNodeInteraction =
    onNode(hasText(option) and isSelectable() and hasAnyAncestor(hasTestTag(PICKER_TAG)))

/**
 * Opens the picker of the sheet row called [label], as a tap on it does, and picks [option] there.
 * The picker closes on the pick; the sheet under it stays.
 */
internal fun AppRule.pick(label: String, option: String) {
    row(label).performScrollTo().performClick()
    waitForIdle()
    pickerOption(option).performClick()
    waitForIdle()
    onNode(hasTestTag(PICKER_TAG)).assertDoesNotExist()
}

/**
 * A tap on a key of the bar, as its own click action takes it. The bar of [ArrangeOnModel] is wider
 * than the window, so some of its keys are drawn out of reach of a finger; the action needs none.
 * The caller waits for the screen to settle, as after any tap.
 */
internal fun SemanticsNodeInteraction.activate() {
    performSemanticsAction(SemanticsActions.OnClick)
}

/**
 * Arrange keys as RexApp shows it, on [model]'s own key arrangement: the sheet while [arranging], and
 * the key bar that the terminal draws from the same arrangement, wide enough for every key and at
 * the bottom of the window with room above it for a group's panel, so a test reads where each key
 * went. Each change the sheet makes goes to the model, as RexApp hands it. The bar holds its
 * modifiers as the terminal screen does, and gives each key it sends to [onKey] (as Rex is sent it)
 * or [onDeskKey] (with the modifiers held for it). Without [bar] there is the sheet alone.
 */
@Composable
internal fun ArrangeOnModel(
    model: RexViewModel,
    arranging: Boolean,
    onArranging: (Boolean) -> Unit,
    bar: Boolean = true,
    onKey: (KeyEvent) -> Unit = {},
    onDeskKey: (DeskKey, KeyModifiers) -> Unit = { _, _ -> },
) {
    var mods by remember { mutableStateOf(KeyModifiers()) }
    val arrangement by model.keyArrangement.collectAsState()
    val ctrlC by model.keyBarCtrlC.collectAsState()
    RexTheme(DesignMode.Light) {
        if (bar) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
                Box(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).requiredWidth(BAR_WIDTH_DP.dp)) {
                    KeyBar(
                        mods = mods,
                        busy = false,
                        imeUp = false,
                        onMod = { mods = mods.tap(it, 0L) },
                        onKey = { key, own ->
                            onKey(mods.event(key, own))
                            mods = mods.consume()
                        },
                        onDeskKey = {
                            onDeskKey(it, mods)
                            mods = mods.consume()
                        },
                        onNewLine = {},
                        onPaste = {},
                        onAttach = {},
                        attachReady = true,
                        onKeyboard = {},
                        arrangement = arrangement,
                        ctrlC = ctrlC,
                    )
                }
            }
        }
        if (arranging) {
            ArrangeKeysSheet(
                arrangement = arrangement,
                onChange = model::setKeyArrangement,
                onDismiss = { onArranging(false) },
            )
        }
    }
}

/**
 * Wide enough for the key pill and the right pill to show whole beside the left pill: 20 dp of the
 * bar's margins, the left pill's 102, the right pill's 140 and the gap, which leaves the key pill
 * room for sixteen keys of 44 dp: the default twelve, and a few added.
 */
private const val BAR_WIDTH_DP = 1000
