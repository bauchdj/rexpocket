package me.leaver.rexpocket.ui

import android.app.Application
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.CtrlCKey
import me.leaver.rexpocket.core.GestureSettings
import me.leaver.rexpocket.core.KeyBarMode
import me.leaver.rexpocket.core.PaneEdge
import me.leaver.rexpocket.core.Rotation
import me.leaver.rexpocket.core.ScreenPrefs
import me.leaver.rexpocket.core.TopBarHide
import me.leaver.rexpocket.data.HostStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings › Screen and the key-by-key row on Settings › Keyboard as a person uses them: each row
 * starts at its phone-first default, a pick in its picker shows on the row, reaches the view model
 * and the store, and the page entered again still says it. What each choice then does is checked
 * where it acts: KeyboardTest (the top bar, fitting full-screen programs), TerminalImeInputTypeTest
 * (key by key), TerminalViewTest (pane edges).
 */
@RunWith(AndroidJUnit4::class)
class ScreenSettingsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = compose.activity.getString(id)

    private fun row(label: Int): SemanticsNodeInteraction = compose.row(string(label)).performScrollTo()

    private fun tapRow(label: Int) {
        row(label).performClick()
        compose.waitForIdle()
    }

    private fun pick(label: Int, option: Int) = compose.pick(string(label), string(option))

    private fun assertRowSays(label: Int, detail: Int) {
        row(label).assert(hasText(string(detail)))
    }

    private fun back() {
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.waitForIdle()
    }

    private fun inSettings(page: Int, block: (RexViewModel, Application) -> Unit) {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.openSettings()
            tapRow(page)
            block(model, app)
        }
    }

    @Test
    fun eachScreenRowStartsAtItsDefaultAndKeepsWhatIsPicked() = inSettings(R.string.settings_screen) { model, app ->
        assertRowSays(R.string.topbar_title, R.string.topbar_keyboard_programs)
        assertRowSays(R.string.fullscreen_resize, R.string.gesture_on)
        assertRowSays(R.string.pane_edge_title, R.string.pane_edge_program)

        pick(R.string.topbar_title, R.string.topbar_never)
        assertRowSays(R.string.topbar_title, R.string.topbar_never)
        pick(R.string.fullscreen_resize, R.string.gesture_off)
        assertRowSays(R.string.fullscreen_resize, R.string.gesture_off)
        pick(R.string.pane_edge_title, R.string.pane_edge_terminal)
        assertRowSays(R.string.pane_edge_title, R.string.pane_edge_terminal)

        val expected = ScreenPrefs(topBarHide = TopBarHide.Never, resize = false, paneEdge = PaneEdge.Terminal)
        assertEquals(expected, model.screenPrefs.value)
        assertEquals(expected, HostStore(app).screenPrefs())
        back()
        tapRow(R.string.settings_screen)
        assertRowSays(R.string.topbar_title, R.string.topbar_never)
        assertRowSays(R.string.fullscreen_resize, R.string.gesture_off)
        assertRowSays(R.string.pane_edge_title, R.string.pane_edge_terminal)
    }

    @Test
    fun fullScreenAndRotationStartAtTheirDefaultsAndRotationHoldsTheApp() = inSettings(R.string.settings_screen) { model, app ->
        assertRowSays(R.string.fullscreen_keybar, R.string.gesture_off)
        assertRowSays(R.string.rotation_title, R.string.rotation_phone)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, compose.activity.requestedOrientation)

        pick(R.string.fullscreen_keybar, R.string.gesture_on)
        assertRowSays(R.string.fullscreen_keybar, R.string.gesture_on)
        pick(R.string.rotation_title, R.string.rotation_portrait)
        assertRowSays(R.string.rotation_title, R.string.rotation_portrait)
        compose.waitForIdle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, compose.activity.requestedOrientation)

        val expected = ScreenPrefs(keyBarInFullScreen = true, rotation = Rotation.Portrait)
        assertEquals(expected, model.screenPrefs.value)
        assertEquals(expected, HostStore(app).screenPrefs())
        pick(R.string.rotation_title, R.string.rotation_phone)
        compose.waitForIdle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, compose.activity.requestedOrientation)
    }

    @Test
    fun theTopBarPickerListsEveryChoiceWithWhatItDoes() = inSettings(R.string.settings_screen) { _, _ ->
        tapRow(R.string.topbar_title)
        compose.onAllNodes(isSelectable() and hasAnyAncestor(hasTestTag(PICKER_TAG))).assertCountEquals(TopBarHide.entries.size)
        for (mode in TopBarHide.entries) {
            val c = choice(mode)
            compose.pickerOption(string(c.label)).assert(hasText(string(c.description)))
        }
        compose.pickerOption(string(R.string.topbar_keyboard_programs)).assertIsSelected()
    }

    /** The old release's Terminal controls reset, now at the foot of Keyboard: everything there back, after a confirm. */
    @Test
    fun resetPutsTheKeyboardPageBackAfterAConfirm() = inSettings(R.string.settings_keyboard) { model, app ->
        compose.runOnUiThread {
            model.setAutocorrect(true)
            model.setVoiceTyping(true)
            model.setKeyBarCtrlC(CtrlCKey.Hold)
            model.setKeyBarMode(KeyBarMode.Never)
            model.setKeyBarDeskHides(false)
            model.setGestures(GestureSettings(waitForDoubleTap = true))
            model.setScreenPrefs(ScreenPrefs(keyByKey = false, topBarHide = TopBarHide.Never))
        }
        compose.waitForIdle()
        tapRow(R.string.controls_reset)
        // Nothing changes before the confirm.
        assertEquals(true, model.autocorrect.value)
        compose.onNode(hasText(string(R.string.notifications_reset_confirm)) and hasClickAction()).performClick()
        compose.waitForIdle()
        assertEquals(false, model.autocorrect.value)
        assertEquals(false, model.voiceTyping.value)
        assertEquals(CtrlCKey.Tap, model.keyBarCtrlC.value)
        assertEquals(KeyBarMode.Always, model.keyBarMode.value)
        assertEquals(true, model.keyBarDeskHides.value)
        assertEquals(GestureSettings(), model.gestures.value)
        // Key by key is the Keyboard page's; the top bar is Screen's and stays as chosen.
        assertEquals(ScreenPrefs(topBarHide = TopBarHide.Never), model.screenPrefs.value)
        val store = HostStore(app)
        assertEquals(false, store.autocorrect())
        assertEquals(KeyBarMode.Always, store.keyBarMode())
        assertEquals(ScreenPrefs(topBarHide = TopBarHide.Never), store.screenPrefs())
    }

    @Test
    fun keyByKeyIsOnUntilTurnedOff() = inSettings(R.string.settings_keyboard) { model, app ->
        assertRowSays(R.string.fullscreen_keys, R.string.gesture_on)
        pick(R.string.fullscreen_keys, R.string.gesture_off)
        assertRowSays(R.string.fullscreen_keys, R.string.gesture_off)
        assertEquals(false, model.screenPrefs.value.keyByKey)
        assertEquals(false, HostStore(app).screenPrefs().keyByKey)
        // Only that choice was stored: the others keep following their defaults.
        assertEquals(ScreenPrefs(keyByKey = false), HostStore(app).screenPrefs())
    }
}
