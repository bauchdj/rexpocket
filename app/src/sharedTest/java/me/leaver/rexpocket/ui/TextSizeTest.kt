package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.PocketSession
import me.leaver.rexpocket.core.SessionView
import me.leaver.rexpocket.core.TabTextSizes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The terminal's text size where a person can find it: the ⋮ menu's Text size row for the tab on
 * screen, the default for new tabs in Settings, and the one-time pinch hint. Runs on the JVM and
 * on a device; the sheet's rows are scrolled to, for a short screen.
 */
@RunWith(AndroidJUnit4::class)
class TextSizeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // The terminal pane is drawn by libghostty.
    @Before
    fun needsGhostty() = assumeTrue("libghostty is not built for this computer", ghosttyLoads())

    private lateinit var model: RexViewModel
    private val acts = mutableListOf<suspend PocketSession.() -> Unit>()
    private var state by mutableStateOf(liveState())
    private var hint by mutableStateOf(false)

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun start() {
        compose.runOnUiThread { model = termModel() }
        compose.setContent { TermOnModel(model, state, onAct = { acts += it }, pinchHint = hint) }
        compose.waitForIdle()
    }

    private fun openMenu() {
        compose.onNodeWithContentDescription(string(R.string.action_more)).performClick()
        compose.waitForIdle()
    }

    private fun bigger() {
        compose.onNodeWithContentDescription(string(R.string.text_size_bigger)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun smaller() {
        compose.onNodeWithContentDescription(string(R.string.text_size_smaller)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun reset() {
        compose.onNodeWithContentDescription(string(R.string.text_size_reset_a11y)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    /** The Text size row says [percent] (the grid it gives the pane follows it, once the pane is measured). */
    private fun rowSays(percent: Int) {
        compose.onNode(hasText(string(R.string.text_size_row)) and hasText("$percent%", substring = true)).performScrollTo().assertExists()
    }

    private val buildKey = TabTextSizes.key(null, TEST_SESSION, "window:build")

    @Test
    fun theRowStepsThisTabAndResetGoesBackToTheDefault() {
        start()
        openMenu()
        rowSays(100)
        compose.onNodeWithContentDescription(string(R.string.text_size_reset_a11y)).performScrollTo().assertIsNotEnabled()
        bigger()
        bigger()
        // The sheet stays open: what the row changes shows on it.
        rowSays(120)
        assertEquals(1.2f, model.textSizes.sizes.of(buildKey, 1f), 0.001f)
        assertEquals("the default is left alone", 1f, model.fontScale.value, 0.001f)
        smaller()
        rowSays(110)
        compose.onNodeWithContentDescription(string(R.string.text_size_reset_a11y)).performScrollTo().assertIsEnabled()
        reset()
        rowSays(100)
        assertTrue(model.textSizes.sizes.sizes.isEmpty())
    }

    /**
     * A size pinched past 180% stays what it is on the row, and + and − step from it: one range
     * everywhere, the pinch's (6-40 sp).
     */
    @Test
    fun aPinchedSizeShowsAsItIsAndStepsFromThere() {
        start()
        // What the pane's pinch hands the screen: its new size in sp, over the 12 sp base.
        compose.runOnUiThread { model.textSizes.sizes = model.textSizes.sizes.with(buildKey, 30f / 12f, 1f) }
        openMenu()
        rowSays(250)
        bigger()
        rowSays(260)
        smaller()
        smaller()
        rowSays(240)
    }

    @Test
    fun anotherTabFollowsTheDefaultWhileThisOneKeepsItsOwn() {
        start()
        openMenu()
        smaller()
        rowSays(90)
        // The default changes in Settings: this tab keeps its own, a new tab starts at the default.
        compose.runOnUiThread { model.setFont(1.3f) }
        compose.waitForIdle()
        rowSays(90)
        val logs = tabOf(testPane("logs"), id = "window:logs", label = "logs")
        compose.runOnUiThread {
            state = liveState(logs).copy(view = SessionView(3, TEST_SESSION, "work", logs.id, listOf(logs)))
        }
        compose.waitForIdle()
        rowSays(130)
    }

    @Test
    fun thePinchHintShowsOnceAndIsRemembered() {
        start()
        hint = true
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.pinch_hint)).assertExists()
        compose.onNodeWithText(string(R.string.pinch_hint_dismiss)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.pinch_hint)).assertDoesNotExist()
        assertFalse(model.pinchHint.value)
        assertFalse("a new start does not show it again", RexViewModel(compose.activity.application).pinchHint.value)
    }

    @Test
    fun changingTheSizeIsFindingItSoTheHintGoes() {
        start()
        hint = true
        compose.waitForIdle()
        openMenu()
        bigger()
        assertFalse(model.pinchHint.value)
    }

    /** Settings › Terminal: the default for new tabs, with − and + and a Reset to 100%. */
    @Test
    fun theDefaultForNewTabsIsInSettingsWithAReset() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val m = desk.launch(compose, app)
            compose.setContent { RexPocketApp(m) }

            compose.openSettings()
            compose.tapRow(string(R.string.settings_group_terminal))
            compose.onNodeWithText(string(R.string.text_size_new_tabs, 100)).performScrollTo().assertExists()
            compose.onNodeWithContentDescription(string(R.string.text_size_reset_a11y)).performScrollTo().assertIsNotEnabled()
            bigger()
            assertEquals(1.1f, m.fontScale.value, 0.001f)
            compose.onNodeWithText(string(R.string.text_size_new_tabs, 110)).assertExists()
            reset()
            assertEquals(1f, m.fontScale.value, 0.001f)
            // Kept, as Settings are.
            bigger()
            assertEquals(1.1f, RexViewModel(app).fontScale.value, 0.001f)
        }
    }
}
