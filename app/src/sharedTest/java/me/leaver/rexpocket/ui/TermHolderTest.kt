package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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

/**
 * The terminal screen when the pane is in another client's hands: it says so, and the phone can take
 * it back. The notice says "Sized by another client"; Take over is what its tap does, as TalkBack
 * reads it. It waits 700 ms on the test's clock before it shows, so that a claim over in a moment
 * says nothing (PaneHolderTest has that wait).
 */
@RunWith(AndroidJUnit4::class)
class TermHolderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // The terminal pane is drawn by libghostty.
    @Before
    fun needsGhostty() = assumeTrue("libghostty is not built for this computer", ghosttyLoads())

    private fun string(id: Int) = compose.activity.getString(id)

    /** A node whose tap is labelled [label]. */
    private fun tapLabelled(label: String) = SemanticsMatcher("tap labelled \"$label\"") {
        it.config.getOrNull(SemanticsActions.OnClick)?.label == label
    }

    @Test
    fun aPaneHeldElsewhereOffersToTakeItOver() {
        var taken = 0
        compose.setContent { TermOnState(liveState(released = true), onAct = { taken++ }) }
        val takeOver = compose.onNode(tapLabelled(string(R.string.action_take_over)))
        // waitUntil moves the test's clock past the notice's wait.
        compose.waitUntil(5_000) { compose.onAllNodes(tapLabelled(string(R.string.action_take_over))).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(string(R.string.holder_other_title)).assertIsDisplayed()
        takeOver.assertIsDisplayed()
        takeOver.performClick()
        compose.waitForIdle()
        assertEquals(1, taken)
    }

    @Test
    fun aPaneThePhoneHoldsDoesNot() {
        compose.setContent { TermOnState(liveState()) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        compose.onAllNodes(tapLabelled(string(R.string.action_take_over))).assertCountEquals(0)
        compose.onAllNodesWithText(string(R.string.holder_other_title)).assertCountEquals(0)
    }
}
