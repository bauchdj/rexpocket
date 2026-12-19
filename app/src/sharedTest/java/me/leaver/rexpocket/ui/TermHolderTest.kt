package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The terminal screen when the pane is in another client's hands: it says so, and the phone can take it back. */
@RunWith(AndroidJUnit4::class)
class TermHolderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // The terminal pane is drawn by libghostty.
    @Before
    fun needsGhostty() = assumeTrue("libghostty is not built for this computer", ghosttyLoads())

    @Test
    fun `a pane held elsewhere offers to take it over`() {
        var taken = 0
        compose.setContent { TermOnState(liveState(released = true), onAct = { taken++ }) }
        val take = compose.activity.getString(R.string.action_take_over)
        compose.onNodeWithText(take).assertIsDisplayed()
        compose.onNodeWithText(take).performClick()
        assertEquals(1, taken)
    }

    @Test
    fun `a pane the phone holds does not`() {
        compose.setContent { TermOnState(liveState()) }
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.action_take_over)).assertDoesNotExist()
    }
}
