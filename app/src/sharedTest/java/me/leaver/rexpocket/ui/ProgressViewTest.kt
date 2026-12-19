package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.PaneProgress
import me.leaver.rexpocket.core.ProgressState
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A program's progress bar (OSC 9;4) where the person looks: along the top of the pane for the tab,
 * under each pane's segment of the pane bar, and on the tab's row on the home, read by TalkBack as a
 * progress bar with its words. The terminal on the app's real view model; the home on ScriptedRex,
 * its desk's program reporting.
 */
@RunWith(AndroidJUnit4::class)
class ProgressViewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    /** The bars on screen, as the tree before TalkBack merges them has them. */
    private fun bars(vararg inside: String) =
        compose.onAllNodes(inside.fold(hasTestTag(PROGRESS_TAG)) { all, tag -> all and hasAnyAncestor(hasTestTag(tag)) }, useUnmergedTree = true)

    private fun range(info: ProgressBarRangeInfo) = SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, info)

    @Test
    fun thePaneShowsTheTabBarAlongItsTopAndEachPaneItsOwnInThePaneBar() {
        // The terminal pane is drawn by libghostty.
        assumeTrue("libghostty is not built for this computer", ghosttyLoads())
        val tab = tabOf(testPane("left"), testPane("right"))
        val state = liveState(tab).copy(
            progress = mapOf(
                "block:left" to PaneProgress(ProgressState.Normal, 42),
                "block:right" to PaneProgress(ProgressState.Paused, 50),
            ),
        )
        compose.setContent { TermOnModel(termModel(), state) }
        compose.waitForIdle()

        // The focused pane's bar is the tab's, over the top of the pane.
        val top = bars(PANE_TAG)
        assertEquals(1, top.fetchSemanticsNodes().size)
        top[0].assertIsDisplayed()
        top[0].assert(hasContentDescription(string(R.string.progress_normal, 42)))
        top[0].assert(range(ProgressBarRangeInfo(0.42f, 0f..1f)))

        // Under the pane bar's segments, each pane's own: the other pane's says it is paused.
        val segments = bars(DOCK_TAG)
        assertEquals(2, segments.fetchSemanticsNodes().size)
        val paused = segments.filter(hasContentDescription(string(R.string.progress_paused, 50)))
        assertEquals(1, paused.fetchSemanticsNodes().size)
        paused[0].assert(range(ProgressBarRangeInfo(0.5f, 0f..1f)))
        assertEquals(1, segments.filter(hasContentDescription(string(R.string.progress_normal, 42))).fetchSemanticsNodes().size)
    }

    @Test
    fun aBarWithNoPercentIsBusyAndAFailedOneSaysSoAndARemovedOneGoes() {
        assumeTrue("libghostty is not built for this computer", ghosttyLoads())
        val state = liveState().copy(progress = mapOf("block:left" to PaneProgress(ProgressState.Indeterminate)))
        var shown by mutableStateOf(state)
        compose.setContent { TermOnModel(termModel(), shown) }
        compose.waitForIdle()
        var bar = bars(PANE_TAG)[0]
        bar.assert(hasContentDescription(string(R.string.progress_busy)))
        bar.assert(range(ProgressBarRangeInfo.Indeterminate))

        shown = state.copy(progress = mapOf("block:left" to PaneProgress(ProgressState.Error)))
        compose.waitForIdle()
        bar = bars(PANE_TAG)[0]
        bar.assertIsDisplayed()
        bar.assert(hasContentDescription(string(R.string.progress_error_plain)))

        shown = state.copy(progress = emptyMap())
        compose.waitForIdle()
        assertEquals(0, bars().fetchSemanticsNodes().size)
    }

    @Test
    fun theHomeShowsATabBarWhileItsProgramReportsOne() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            compose.setContent { RexPocketApp(model) }
            val session = desk.ids.first()
            compose.awaitLive(model, desk.host.id, session)

            // The home names a tab that Rex gave no name of its own by its place: Tab 1.
            val tab = string(R.string.tab_number, 1)
            val words = string(R.string.progress_normal, 64)
            fun row() = compose.onAllNodes(hasText(tab) and hasContentDescription(words))
            desk.rex.progress(desk.paneOf(session, 0), 1, 64)
            // The bar is in the tab's row, which TalkBack reads as one: its words join the row's.
            compose.awaitThat { bars().fetchSemanticsNodes().isNotEmpty() }
            val bar = bars()
            assertEquals(1, bar.fetchSemanticsNodes().size)
            bar[0].assertIsDisplayed()
            bar[0].assert(hasContentDescription(words))
            compose.awaitThat { row().fetchSemanticsNodes().isNotEmpty() }
            row().assertCountEquals(1)[0].assertIsDisplayed()

            desk.rex.progress(desk.paneOf(session, 0), 0)
            compose.awaitThat { bars().fetchSemanticsNodes().isEmpty() }
        }
    }
}
