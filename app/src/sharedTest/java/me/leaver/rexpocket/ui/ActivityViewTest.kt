package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.WindowInfo
import me.leaver.rexpocket.data.HomeMarks
import me.leaver.rexpocket.data.SavedHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The home's Needs you and Running filters: what waits on the person, then what failed and what is
 * done that they have not seen, in Rex's priority order; and what runs. A done tab stays until it
 * is seen - opened on the phone or marked as seen (with Undo). Hosts that are not connected are
 * named under the list with Connect. The chips count it all, and the choice is kept.
 *
 * The whole app on its real view model and store, on ScriptedRex, whose programs report statuses as
 * OSC 7501 programs do. Runs on the JVM (Robolectric) and on the emulator.
 */
@RunWith(AndroidJUnit4::class)
class ActivityViewTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val desk = RexOnDesk(listOf("build", "deploy"))
    private var model: RexViewModel? = null

    private val shown get() = desk.ids[0]
    private val other get() = desk.ids[1]

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    /** A host saved and never connected, for the line under the filters. */
    private val away = SavedHost(id = "away-host", label = "build-box", host = "127.0.0.1", port = 9, plaintext = true)

    private fun start(withAway: Boolean = false): RexViewModel {
        val app = freshApp()
        val store = desk.saveFor(app)
        if (withAway) store.upsert(away)
        // The away host is saved and not one of the connected ones.
        store.setConnectedHosts(listOf(desk.host.id))
        val m = launchedModel(compose, app)
        model = m
        compose.setContent { RexPocketApp(m) }
        compose.awaitLive(m, desk.host.id, shown)
        compose.awaitThat { state(m).views.containsKey(other) }
        return m
    }

    @After
    fun stop() {
        model?.let { m -> compose.disconnectAll(m) }
        desk.close()
    }

    private fun state(m: RexViewModel): PocketState = m.hostStates.value.getValue(desk.host.id)

    private fun tabs(m: RexViewModel, session: String): List<WindowInfo> = state(m).views.getValue(session).windows

    private fun chip(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun needsYouChip() = compose.onNode(hasText("Needs you ", substring = true) and hasClickAction())

    private fun needsYou() {
        needsYouChip().performClick()
        compose.waitForIdle()
    }

    private fun seen(text: String, substring: Boolean = false) =
        compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    private fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    @Test
    fun needsYouListsWaitingThenFailedThenDoneAndRunningIsItsOwn() {
        val m = start()
        val failedTab = tabs(m, shown)[1]
        val runningTab = tabs(m, shown)[0]
        val doneTab = tabs(m, other)[0]
        val waitingTab = tabs(m, other)[1]
        desk.rex.report(failedTab.blocks[0].id, "error", msg = "failed: prompt_failed: 401", app = "pi")
        desk.rex.report(doneTab.blocks[0].id, "done", msg = "built the image", app = "pi")
        desk.rex.report(waitingTab.blocks[0].id, "blocked", msg = "Apply 3 to add?", app = "terraform")
        desk.rex.report(runningTab.blocks[0].id, "working", msg = "compiling the crate", app = "cargo")
        compose.awaitThat { state(m).blockStatus.size == 4 }
        compose.waitForIdle()
        chip(string(R.string.filter_needs_you, 3)).assertExists()
        chip(string(R.string.filter_running, 1)).assertExists()

        needsYou()
        val order = listOf(top("Apply 3 to add?"), top("failed: prompt_failed: 401"), top("built the image"))
        assertEquals("Rex's priority: waiting, failed, done", order.sorted(), order)
        assertTrue("a running tab is not in Needs you", !seen("compiling the crate"))
        compose.onNodeWithText("failed: prompt_failed: 401").assertIsDisplayed()

        chip(string(R.string.filter_running, 1)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("compiling the crate").assertExists()
        assertTrue(!seen("Apply 3 to add?"))
        // The choice is kept for the next start.
        assertEquals(HomeFilter.Running, m.homeFilter.value)
    }

    @Test
    fun aRowOpensThePaneThatReportedAndADoneOneIsThenSeen() {
        // The terminal pane is drawn by libghostty.
        assumeTrue("libghostty is not built for this computer", ghosttyLoads())
        val m = start()
        val tab = tabs(m, other)[1]
        desk.rex.report(tab.blocks[0].id, "done", msg = "built", app = "cargo")
        compose.awaitThat { state(m).blockStatus.isNotEmpty() }
        needsYou()
        compose.onNode(hasText("built", substring = true) and hasClickAction()).performClick()
        compose.awaitThat {
            val ui = m.terminalUi.value
            ui.route == Route.Term && ui.pocket.activeSessionId == other && ui.pocket.view?.focusedBlock()?.id == tab.blocks[0].id
        }
        compose.awaitThat { HomeMarks.key(desk.host.id, tab.blocks[0].id) in m.seenMarks.value }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.awaitThat { m.terminalUi.value.route == Route.Home }
        compose.awaitThat { !seen("built") }
        chip(string(R.string.filter_needs_you, 0)).assertExists()
    }

    @Test
    fun aDoneTabStaysUntilMarkedAsSeenWhichUndoTakesBack() {
        val m = start()
        val tab = tabs(m, other)[0]
        desk.rex.report(tab.blocks[0].id, "done", msg = "Upgraded 12 packages", app = "brew")
        compose.awaitThat { state(m).blockStatus.isNotEmpty() }
        needsYou()
        compose.onNodeWithText("Upgraded 12 packages").assertExists()
        val markSeen = hasText(string(R.string.home_mark_seen)) and hasClickAction()
        compose.onNode(markSeen).performClick()
        compose.awaitThat { !seen("Upgraded 12 packages") }
        compose.onNodeWithText(string(R.string.home_marked_seen)).assertExists()
        compose.onNode(hasText(string(R.string.action_undo)) and hasClickAction()).performClick()
        compose.awaitThat { seen("Upgraded 12 packages") }
        // A new report is news again, whatever was seen before.
        compose.onNode(markSeen).performClick()
        compose.awaitThat { !seen("Upgraded 12 packages") }
        desk.rex.report(tab.blocks[0].id, "done", msg = "Upgraded 13 packages", app = "brew")
        compose.awaitThat { seen("Upgraded 13 packages") }
    }

    @Test
    fun aHostThatIsNotConnectedIsNamedUnderTheListWithConnect() {
        start(withAway = true)
        needsYou()
        compose.onNodeWithText(string(R.string.home_not_connected_line, away.label)).assertExists()
        compose.onNode(hasText(string(R.string.action_connect)) and hasClickAction()).assertExists()
    }

    @Test
    fun nothingIsSaidOnlyWhenNothingNeedsYouAndATabLeavesWhenItsRecordGoes() {
        val m = start()
        needsYou()
        compose.onNodeWithText(string(R.string.filter_needs_you_none)).assertIsDisplayed()
        val block = tabs(m, shown)[0].blocks[0].id
        desk.rex.report(block, "blocked", msg = "Run it?")
        compose.awaitThat { seen("Run it?") }
        desk.rex.report(block, null)
        compose.awaitThat { seen(string(R.string.filter_needs_you_none)) }
        assertEquals(HomeFilter.NeedsYou, m.homeFilter.value)
    }
}
