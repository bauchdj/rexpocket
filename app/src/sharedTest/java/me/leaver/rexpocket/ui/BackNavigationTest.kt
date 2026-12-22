package me.leaver.rexpocket.ui

import android.app.Application
import android.app.Dialog
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.leaver.rexpocket.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Back as the phone's back gesture or button gives it goes one step back, and leaves the app only
 * from the top: a Settings page to the page it opened from, the first page to what Settings was
 * opened over, Find to the pane, the terminal to the home. A sheet is a window of its own, so Back
 * reaches it first; the owner's report (pocket.212) was that Back from a Settings page closed all of
 * Settings.
 */
@RunWith(AndroidJUnit4::class)
class BackNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = compose.activity.getString(id)

    /**
     * Back as the system delivers it: a back key to the window in focus, a sheet's when one is open,
     * which Android turns into that window's back callback as it does the gesture. Robolectric runs
     * the test on the app's own thread, where Instrumentation will not send keys: there the key goes
     * to the window itself, the sheet's dialog when one is showing (found through Robolectric's
     * ShadowDialog, by name, as the device build has no Robolectric), else the activity's.
     */
    private fun systemBack() {
        if (onRobolectric) {
            val dialog = Class.forName("org.robolectric.shadows.ShadowDialog").getMethod("getLatestDialog").invoke(null) as Dialog?
            val window = dialog?.takeIf { it.isShowing }?.window ?: compose.activity.window
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                window.decorView.dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_BACK))
            }
        } else {
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        }
        compose.waitForIdle()
    }

    /** Taps a sheet row, scrolled into view first: a long sheet keeps its lower rows below the edge. */
    private fun tap(label: Int) {
        compose.row(string(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun shows(label: Int) = compose.onAllNodes(hasText(string(label)) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()

    private fun assertRow(label: Int, situation: String) {
        try {
            compose.awaitThat(5_000) { shows(label) }
        } catch (e: AssertionError) {
            throw AssertionError("$situation: no row \"${string(label)}\"", e)
        }
    }

    private fun sheetOpen() = compose.onAllNodes(hasTestTag(ACTION_SHEET_TAG)).fetchSemanticsNodes().isNotEmpty()

    private fun assertNoSheet(situation: String) {
        try {
            compose.awaitThat(5_000) { !sheetOpen() }
        } catch (e: AssertionError) {
            throw AssertionError("$situation: a sheet is still open", e)
        }
    }

    private fun findOpen() = compose.onAllNodes(hasContentDescription(string(R.string.find_close))).fetchSemanticsNodes().isNotEmpty()

    private fun imeUp(): Boolean {
        var up = false
        compose.runOnUiThread {
            up = ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        return up
    }

    /**
     * Puts the keyboard away with Back if it comes up within [ms]. A keyboard still rising takes the
     * Back meant for the screen under it, so the test waits for it rather than looking once.
     */
    private fun backPastKeyboard(ms: Long = 2_000) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            compose.waitForIdle()
            if (imeUp()) {
                systemBack()
                compose.awaitThat(5_000) { !imeUp() }
                return
            }
            Thread.sleep(50)
        }
    }

    private fun openMenu() {
        compose.onNodeWithContentDescription(string(R.string.action_more)).performClick()
        compose.waitForIdle()
    }

    @Test
    fun backWalksUpSettingsPagesAndThenClosesSettings() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.openSettings()
            tap(R.string.settings_keyboard)
            tap(R.string.controls_title)
            assertRow(R.string.gesture_tap, "Terminal controls is open")

            systemBack()
            assertRow(R.string.controls_title, "Back from Terminal controls goes to Keyboard, where it opened")
            systemBack()
            assertRow(R.string.settings_keyboard, "Back from Keyboard goes to the first page of Settings")
            systemBack()
            assertNoSheet("Back from the first page closes Settings")
            assertEquals("Settings closed over the home leaves the home", Route.Home, model.terminalUi.value.route)
        }
    }

    @Test
    fun aScreenSettingsOpenedGoesBackToSettings() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.openSettings()
            tap(R.string.settings_developer)
            compose.awaitThat(5_000) { compose.onAllNodes(hasText(string(R.string.diagnostics))).fetchSemanticsNodes().isNotEmpty() }
            assertFalse("Diagnostics is a screen of its own", shows(R.string.settings_developer))

            systemBack()
            assertRow(R.string.settings_developer, "Back from Diagnostics goes to Settings, where it opened")
            systemBack()
            assertNoSheet("Back from the first page closes Settings")
        }
    }

    /**
     * The app set on the activity as MainActivity sets it, from this one place every time: saved
     * state finds its values again by where they sit in the composition, so the first content and
     * the one after a recreation must be the same lambda (the test rule's own setContent is another).
     */
    private fun show(model: RexViewModel) {
        compose.activityRule.scenario.onActivity { it.setContent { RexPocketApp(model) } }
        compose.waitForIdle()
    }

    /**
     * The activity made again, as Android makes it after a change of configuration it does not
     * handle itself (a theme, a font size, a language): [model] stays, as the activity's view model
     * store outlives the activity, the saved state comes back and the app is composed anew. With
     * [processDeath] the model goes too, as when Android stopped the app in the background: only the
     * saved state is left, and a new model starts as MainActivity starts one after that.
     */
    private fun recreate(desk: RexOnDesk, app: Application, model: RexViewModel, processDeath: Boolean = false): RexViewModel {
        compose.activityRule.scenario.recreate()
        val next = if (processDeath) desk.launch(compose, app, recreated = true) else model
        show(next)
        return next
    }

    private fun backupOpen() = compose.onAllNodes(hasTestTag(BACKUP_TAG)).fetchSemanticsNodes().isNotEmpty()

    /** Settings › General › Export and import settings, open over the home. */
    private fun openBackup(model: RexViewModel) {
        compose.openSettings()
        tap(R.string.settings_group_general)
        tap(R.string.backup_title)
        compose.awaitThat(5_000) { backupOpen() }
        assertEquals("the backup sheet is the model's", true, model.settingsBackup.step.value != null)
    }

    @Test
    fun settingsComesBackOnItsPageAfterARecreation() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            show(model)
            compose.openSettings()
            tap(R.string.settings_keyboard)
            assertRow(R.string.controls_title, "Keyboard is open")

            recreate(desk, app, model)
            assertRow(R.string.controls_title, "Settings comes back on Keyboard after a recreation")
            systemBack()
            assertRow(R.string.settings_keyboard, "Back from Keyboard still goes to the first page")
            systemBack()
            assertNoSheet("Back from the first page closes Settings")
        }
    }

    /** Sol's case (Release B): the backup sheet is the model's and outlived the way back to Settings. */
    @Test
    fun theBackupSheetGoesBackToSettingsAfterARecreation() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            show(model)
            openBackup(model)

            recreate(desk, app, model)
            compose.awaitThat(5_000) { backupOpen() }
            systemBack()
            compose.awaitThat(5_000) { !backupOpen() }
            assertRow(R.string.backup_title, "Back from the backup sheet goes to Settings › General after a recreation")
            systemBack()
            assertRow(R.string.settings_group_general, "then to the first page")
            systemBack()
            assertNoSheet("Back from the first page closes Settings")
            assertEquals(Route.Home, model.terminalUi.value.route)
        }
    }

    /**
     * After Android stopped the app in the background a screen Settings opened comes back with its
     * way back, and one the model held (backup) is gone with the model: Settings is back on its page.
     */
    @Test
    fun aScreenSettingsOpenedKeepsItsWayBackWhenAndroidStopsTheApp() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            var model = desk.launch(compose, app)
            show(model)
            compose.openSettings()
            tap(R.string.settings_developer)
            compose.awaitThat(5_000) { compose.onAllNodes(hasText(string(R.string.diagnostics))).fetchSemanticsNodes().isNotEmpty() }

            model = recreate(desk, app, model, processDeath = true)
            compose.awaitThat(5_000) { compose.onAllNodes(hasText(string(R.string.diagnostics))).fetchSemanticsNodes().isNotEmpty() }
            assertFalse("Diagnostics comes back as it was", shows(R.string.settings_developer))
            systemBack()
            assertRow(R.string.settings_developer, "Back from Diagnostics goes to Settings after Android stopped the app")
            systemBack()
            assertNoSheet("Back from the first page closes Settings")

            openBackup(model)
            model = recreate(desk, app, model, processDeath = true)
            assertRow(R.string.backup_title, "the backup went with the model: Settings is back on General")
            assertFalse("no backup sheet without its model", backupOpen())
            systemBack()
            assertRow(R.string.settings_group_general, "then the first page")
            systemBack()
            assertNoSheet("Back from the first page closes Settings")
        }
    }

    @Test
    fun backFromSettingsAndFindGoesToTheTerminalAndThenToTheHome() {
        assumeTrue("libghostty is not here to draw the pane", ghosttyLoads())
        RexOnDesk(labels = listOf("build")).use { desk ->
            val app = freshApp()
            desk.saveFor(app, lastSession = desk.ids[0])
            val model = desk.launch(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.awaitThat { model.terminalUi.value.route == Route.Term && model.terminalUi.value.pocket.view != null }

            openMenu()
            tap(R.string.settings)
            tap(R.string.settings_keyboard)
            assertRow(R.string.controls_title, "Keyboard is open")
            systemBack()
            assertRow(R.string.settings_keyboard, "Back from Keyboard goes to the first page")
            systemBack()
            assertNoSheet("Back from the first page closes Settings")
            assertEquals("Settings opened in the terminal goes back to the terminal", Route.Term, model.terminalUi.value.route)

            openMenu()
            tap(R.string.find_title)
            compose.awaitThat(5_000) { findOpen() }
            // The find field may raise the keyboard: Back puts that away first, as the system does.
            backPastKeyboard()
            systemBack()
            compose.awaitThat(5_000) { !findOpen() }
            assertEquals("Back closes Find and stays in the terminal", Route.Term, model.terminalUi.value.route)

            // The pane may take the keyboard as Find closes; that too goes first.
            backPastKeyboard()
            systemBack()
            compose.awaitThat(5_000) { model.terminalUi.value.route == Route.Home }
        }
    }
}
