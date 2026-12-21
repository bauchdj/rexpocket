package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.core.BarKey
import me.leaver.rexpocket.core.KeyArrangement
import me.leaver.rexpocket.core.KeyPreset
import me.leaver.rexpocket.core.Pill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the key bar keeps when the activity is made again, as on a rotation: the group panel that
 * was open stays open, and only that one. Back puts an open panel away, and a group's key opens its
 * panel from any pill. The bar is the app's, on the app's view model.
 */
@RunWith(AndroidJUnit4::class)
class KeyBarStateTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun panelKeys(id: String, text: String) =
        compose.onAllNodes(hasText(text) and hasAnyAncestor(hasTestTag(groupPanelTag(id))), useUnmergedTree = true)
            .fetchSemanticsNodes().size

    @Test
    fun theOpenGroupPanelStaysOpenAcrossARotation() {
        lateinit var model: RexViewModel
        compose.runOnUiThread {
            model = RexViewModel(freshApp())
            model.setKeyArrangement(KeyArrangement().addPreset(KeyPreset.Htop))
        }
        val restoration = StateRestorationTester(compose)
        restoration.setContent { ArrangeOnModel(model, arranging = false, onArranging = {}) }
        compose.waitForIdle()

        compose.onNodeWithTag(groupKeyTag("htop")).activate()
        compose.waitForIdle()
        assertEquals(1, panelKeys("htop", "F10"))

        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals("htop's panel is open again", 1, panelKeys("htop", "F10"))
        assertEquals("and Fn's is not", 0, panelKeys("fn", "F12"))

        // Put away, it stays away.
        compose.onNodeWithTag(groupKeyTag("htop")).activate()
        compose.waitForIdle()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals(0, panelKeys("htop", "F10"))
    }

    @Test
    fun backPutsTheOpenPanelAwayAndAGroupKeyWorksFromTheLeftPill() {
        lateinit var model: RexViewModel
        compose.runOnUiThread {
            model = RexViewModel(freshApp())
            model.setKeyArrangement(KeyArrangement().add(BarKey.Fn, Pill.Left))
        }
        compose.setContent { ArrangeOnModel(model, arranging = false, onArranging = {}) }
        compose.waitForIdle()

        compose.onNode(hasTestTag(groupKeyTag("fn")) and hasAnyAncestor(hasTestTag(LEFT_PILL_TAG))).activate()
        compose.waitForIdle()
        assertEquals(1, panelKeys("fn", "F12"))

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals("back put the panel away", 0, panelKeys("fn", "F12"))
        assertFalse("and nothing else", compose.activity.isFinishing)
    }
}
