package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The notice over a pane that another client sizes, on a device. A pane that has just come on
 * screen is being taken by the phone, as every pane is on sight, so the notice waits: it says
 * nothing of a claim that is over in a moment, and asks for a take over only once the pane stays
 * with someone else. TermHolderTest has the take over itself.
 */
@RunWith(AndroidJUnit4::class)
class PaneHolderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = compose.activity.getString(id)

    private val title get() = string(R.string.holder_other_title)

    @Test
    fun `a pane that stays with another client says so and one tap takes it`() {
        var taken = 0
        compose.setContent { TermOnState(liveState(released = true), onAct = { taken++ }) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(string(R.string.holder_other_action)).assertCountEquals(1)

        compose.onNodeWithText(title).performClick()
        compose.waitForIdle()
        assertEquals("Take over went to the session", 1, taken)
    }

    @Test
    fun `a pane the phone takes at once never shows the notice`() {
        // Not the phone's for a moment, as a pane is when it comes on screen, then the phone's.
        var state by mutableStateOf(liveState(released = true))
        compose.setContent { TermOnState(state) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(300)
        state = liveState()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        compose.onAllNodesWithText(title).assertCountEquals(0)
    }

    @Test
    fun `the notice goes once the phone holds the pane`() {
        var state by mutableStateOf(liveState(released = true))
        compose.setContent { TermOnState(state) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }

        state = liveState()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isEmpty() }
    }
}
