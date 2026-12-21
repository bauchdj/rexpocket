package me.leaver.rexpocket.ui

import android.app.Application
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.CtrlCKey
import me.leaver.rexpocket.core.KeyBarMode
import me.leaver.rexpocket.core.DoubleTapAction
import me.leaver.rexpocket.core.GestureSettings
import me.leaver.rexpocket.core.LongPressAction
import me.leaver.rexpocket.core.TapAction
import me.leaver.rexpocket.data.HostStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings, Keyboard and Terminal controls as a person uses them: each row is tapped on the page the
 * app shows, on the app's own view model, an option picked in the picker it opens, and the row must
 * then say the new value, the store must keep it, and the page entered again must still say it.
 */
@RunWith(AndroidJUnit4::class)
class TerminalControlsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    /** The row called [label], scrolled into view: its label, its detail and what it does, as one node. */
    private fun row(label: Int): SemanticsNodeInteraction = compose.row(string(label)).performScrollTo()

    private fun tapRow(label: Int) {
        row(label).performClick()
        compose.waitForIdle()
    }

    private fun pick(label: Int, option: Int) = compose.pick(string(label), string(option))

    private fun assertRowSays(label: Int, detail: String) {
        row(label).assert(hasText(detail))
    }

    /** Back from Terminal controls to Keyboard, and in again: the page is built anew from the model. */
    private fun reopen() {
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.waitForIdle()
        tapRow(R.string.controls_title)
    }

    /** Settings > Keyboard on the app's own view model, or its Terminal controls page with [controls]. */
    private fun inSettings(controls: Boolean, block: (RexViewModel, Application) -> Unit) {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.openSettings()
            tapRow(R.string.settings_keyboard)
            if (controls) tapRow(R.string.controls_title)
            block(model, app)
        }
    }

    @Test
    fun eachGestureRowSaysWhatItWasJustSetTo() = inSettings(controls = true) { model, app ->
        assertRowSays(R.string.gesture_tap, string(R.string.gesture_open_keyboard))
        pick(R.string.gesture_tap, R.string.gesture_toggle_keyboard)
        assertRowSays(R.string.gesture_tap, string(R.string.gesture_toggle_keyboard))

        assertRowSays(R.string.gesture_double_tap, string(R.string.action_full_screen))
        pick(R.string.gesture_double_tap, R.string.gesture_toggle_keyboard)
        assertRowSays(R.string.gesture_double_tap, string(R.string.gesture_toggle_keyboard))

        assertRowSays(R.string.gesture_long_press, string(R.string.gesture_select))
        pick(R.string.gesture_long_press, R.string.action_full_screen)
        assertRowSays(R.string.gesture_long_press, string(R.string.action_full_screen))

        assertRowSays(R.string.gesture_wait, string(R.string.gesture_off))
        pick(R.string.gesture_wait, R.string.gesture_on)
        assertRowSays(R.string.gesture_wait, string(R.string.gesture_on))

        val expected = GestureSettings(
            tap = TapAction.Toggle,
            doubleTap = DoubleTapAction.Keyboard,
            longPress = LongPressAction.FullScreen,
            waitForDoubleTap = true,
        )
        assertEquals(expected, model.gestures.value)
        assertEquals(expected, HostStore(app).gestures())
        reopen()
        assertRowSays(R.string.gesture_tap, string(R.string.gesture_toggle_keyboard))
        assertRowSays(R.string.gesture_double_tap, string(R.string.gesture_toggle_keyboard))
        assertRowSays(R.string.gesture_long_press, string(R.string.action_full_screen))
        assertRowSays(R.string.gesture_wait, string(R.string.gesture_on))
    }

    @Test
    fun aPickerListsEveryChoiceWithWhatItDoesTheCurrentOneSelected() = inSettings(controls = true) { _, app ->
        tapRow(R.string.gesture_tap)
        val options = compose.onAllNodes(isSelectable() and hasAnyAncestor(hasTestTag(PICKER_TAG)))
        options.assertCountEquals(TapAction.entries.size)
        for (action in TapAction.entries) {
            val c = choice(action)
            val option = compose.pickerOption(string(c.label))
            option.assert(hasText(string(c.description)))
            if (action == TapAction.Keyboard) option.assertIsSelected() else option.assertIsNotSelected()
        }
        // Cancel leaves the setting as it was.
        compose.onNode(hasText(string(R.string.action_cancel)) and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNode(hasTestTag(PICKER_TAG)).assertDoesNotExist()
        assertRowSays(R.string.gesture_tap, string(R.string.gesture_open_keyboard))
        assertEquals(TapAction.Keyboard, HostStore(app).gestures().tap)
    }

    @Test
    fun aTimePickedOnTheSliderShowsOnItsRow() = inSettings(controls = true) { _, app ->
        val phone = ViewConfiguration.getLongPressTimeout()
        assertRowSays(R.string.gesture_long_press_time, string(R.string.gesture_time_system, phone))
        tapRow(R.string.gesture_long_press_time)
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))[0]
            .performSemanticsAction(SemanticsActions.SetProgress) { it(700f) }
        compose.onNodeWithText(string(R.string.action_save)).performClick()
        compose.waitForIdle()
        assertRowSays(R.string.gesture_long_press_time, string(R.string.gesture_time_ms, 700))
        assertEquals(700, HostStore(app).gestures().longPressMs)

        tapRow(R.string.gesture_long_press_time)
        compose.onNodeWithText(string(R.string.gesture_time_use_system)).performClick()
        compose.waitForIdle()
        assertRowSays(R.string.gesture_long_press_time, string(R.string.gesture_time_system, phone))
        assertEquals(0, HostStore(app).gestures().longPressMs)
    }

    @Test
    fun theDoubleTapTimeIsPickedTheSameWayInItsOwnRange() = inSettings(controls = true) { model, app ->
        val phone = ViewConfiguration.getDoubleTapTimeout()
        assertRowSays(R.string.gesture_double_tap_time, string(R.string.gesture_time_system, phone))
        tapRow(R.string.gesture_double_tap_time)
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))[0]
            .performSemanticsAction(SemanticsActions.SetProgress) { it(450f) }
        compose.onNodeWithText(string(R.string.action_save)).performClick()
        compose.waitForIdle()
        assertRowSays(R.string.gesture_double_tap_time, string(R.string.gesture_time_ms, 450))
        assertEquals(450, model.gestures.value.doubleTapMs)
        assertEquals(450, HostStore(app).gestures().doubleTapMs)
        // The long-press time is its own setting: it stays the phone's.
        assertEquals(0, model.gestures.value.longPressMs)
    }

    @Test
    fun theKeyBarRowsSayWhatTheyWereJustSetTo() = inSettings(controls = false) { model, app ->
        // The key bar is always there until the person picks otherwise in its picker.
        assertRowSays(R.string.keybar_title, string(R.string.keybar_always))
        pick(R.string.keybar_title, R.string.keybar_with_keyboard)
        assertRowSays(R.string.keybar_title, string(R.string.keybar_with_keyboard))
        assertEquals(KeyBarMode.Keyboard, model.keyBarMode.value)
        assertEquals(KeyBarMode.Keyboard, HostStore(app).keyBarMode())
        pick(R.string.keybar_title, R.string.keybar_never)
        assertRowSays(R.string.keybar_title, string(R.string.keybar_never))
        assertEquals(KeyBarMode.Never, HostStore(app).keyBarMode())

        // The desk keyboard row is a switch: a desk keyboard hides the bar until it is turned off.
        assertRowSays(R.string.keybar_desk_hides, string(R.string.filter_on))
        tapRow(R.string.keybar_desk_hides)
        assertRowSays(R.string.keybar_desk_hides, string(R.string.filter_off))
        assertEquals(false, model.keyBarDeskHides.value)
        assertEquals(false, HostStore(app).keyBarDeskHides())
        assertEquals("the mode stays", KeyBarMode.Never, HostStore(app).keyBarMode())

        // The C-c key row is a choice: a tap sends it, or a hold sends it unless the program is busy.
        assertRowSays(R.string.keybar_ctrl_c, string(R.string.keybar_ctrl_c_tap))
        pick(R.string.keybar_ctrl_c, R.string.keybar_ctrl_c_hold)
        assertRowSays(R.string.keybar_ctrl_c, string(R.string.keybar_ctrl_c_hold))
        assertEquals(CtrlCKey.Hold, model.keyBarCtrlC.value)
        assertEquals(CtrlCKey.Hold, HostStore(app).keyBarCtrlC())

        // Into Terminal controls and back: the page is built anew, and says the same.
        tapRow(R.string.controls_title)
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.waitForIdle()
        assertRowSays(R.string.keybar_title, string(R.string.keybar_never))
        assertRowSays(R.string.keybar_desk_hides, string(R.string.filter_off))
        assertRowSays(R.string.keybar_ctrl_c, string(R.string.keybar_ctrl_c_hold))
        pick(R.string.keybar_ctrl_c, R.string.keybar_ctrl_c_tap)
        assertRowSays(R.string.keybar_ctrl_c, string(R.string.keybar_ctrl_c_tap))
        assertEquals(CtrlCKey.Tap, HostStore(app).keyBarCtrlC())
    }

    @Test
    fun rowsThatOpenAPageEndInAChevronAndChoicesDoNot() = inSettings(controls = true) { _, _ ->
        for (opens in listOf(R.string.gesture_double_tap_time, R.string.gesture_long_press_time)) {
            assertTrue("${string(opens)} opens a page", compose.rowHasChevron(string(opens)))
        }
        for (steps in listOf(R.string.gesture_tap, R.string.gesture_double_tap, R.string.gesture_long_press, R.string.gesture_wait)) {
            assertFalse("${string(steps)} steps through values", compose.rowHasChevron(string(steps)))
        }
    }

    @Test
    fun onKeyboardArrangeKeysEndsInAChevronAndTheKeyBarRowsDoNot() = inSettings(controls = false) { _, _ ->
        for (opens in listOf(R.string.arrange_title, R.string.controls_title)) {
            assertTrue("${string(opens)} opens a page", compose.rowHasChevron(string(opens)))
        }
        for (steps in listOf(R.string.keybar_title, R.string.keybar_ctrl_c)) {
            assertFalse("${string(steps)} steps through values", compose.rowHasChevron(string(steps)))
        }
    }

    @Test
    fun arrangeKeysOpensFromItsRow() = inSettings(controls = false) { _, _ ->
        tapRow(R.string.arrange_title)
        compose.onNodeWithText(string(R.string.arrange_reset)).performScrollTo().assertExists()
    }
}
