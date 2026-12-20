package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.data.HostStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Two hosts connected at once, each on its own ScriptedRex: both are live on the home with their
 * sessions, a tab opened on one leaves the other connected, Disconnect in a host's ⋮ sheet drops
 * only that host and leaves its one line, whose tap connects it again. The whole app on its real
 * view model and store.
 */
@RunWith(AndroidJUnit4::class)
class MultiHostTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val mac = RexOnDesk(listOf("mac work"), hostId = "mac-host", hostLabel = "mac")
    private val linux = RexOnDesk(listOf("linux work"), hostId = "linux-host", hostLabel = "linux")
    private var model: RexViewModel? = null

    private fun string(id: Int) = compose.activity.getString(id)

    /** Both hosts saved and connected last time, the mac open last. */
    private fun start(): RexViewModel {
        val app = freshApp()
        val store = mac.saveFor(app)
        store.upsert(linux.host)
        store.setConnectedHosts(listOf(mac.host.id, linux.host.id))
        val m = launchedModel(compose, app)
        model = m
        compose.setContent { RexPocketApp(m) }
        compose.awaitThat { live(m, mac) && live(m, linux) }
        return m
    }

    private fun live(m: RexViewModel, desk: RexOnDesk): Boolean =
        m.hostStates.value[desk.host.id]?.let { it.phase == Phase.Live && it.views.containsKey(desk.ids[0]) } == true

    private fun client(m: RexViewModel, desk: RexOnDesk) = m.hostStates.value.getValue(desk.host.id).clientId

    /** The ⋮ of the host on the list at [index]. */
    private fun more(index: Int) =
        compose.onAllNodes(hasContentDescription(string(R.string.action_more)) and hasClickAction())[index]

    @After
    fun stop() {
        model?.let { m -> compose.disconnectAll(m) }
        mac.close()
        linux.close()
    }

    @Test
    fun bothHostsAreLiveAndATabOnOneLeavesTheOtherConnected() {
        // The terminal pane is drawn by libghostty.
        assumeTrue("libghostty is not built for this computer", ghosttyLoads())
        val m = start()
        // Each host's session is on the list, live.
        compose.onNodeWithText("mac work").assertExists()
        compose.onNodeWithText("linux work").assertExists()
        val macClient = client(m, mac)
        // A tab of the linux host's session: the terminal shows it, and the mac stays connected.
        val tab = linux.tabIds(linux.ids[0]).first()
        compose.runOnUiThread { m.openTabOn(linux.host, linux.ids[0], tab) }
        compose.awaitThat {
            val ui = m.terminalUi.value
            ui.route == Route.Term && ui.hostId == linux.host.id && ui.pocket.activeSessionId == linux.ids[0]
        }
        assertTrue(live(m, mac))
        assertEquals(macClient, client(m, mac))
        assertEquals(linux.host.id, HostStore(compose.activity).lastHost())
    }

    @Test
    fun disconnectDropsOnlyThatHostAndItsRowConnectsItAgain() {
        val m = start()
        val linuxClient = client(m, linux)
        // The mac's ⋮ sheet (the first host on the list): Disconnect.
        more(0).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.action_disconnect)).performClick()
        compose.awaitThat { mac.host.id !in m.hostStates.value }
        assertTrue(live(m, linux))
        assertEquals(linuxClient, client(m, linux))
        assertEquals(listOf(linux.host.id), HostStore(compose.activity).connectedHosts(m.hosts.value.map { it.id }))
        // One line for the mac: not connected, and the number of sessions it had.
        val line = string(R.string.host_not_connected) + " · " +
            compose.activity.resources.getQuantityString(R.plurals.session_count, 1, 1)
        compose.awaitThat { compose.onAllNodes(hasText(line)).fetchSemanticsNodes().isNotEmpty() }
        // The row's tap connects it, beside the linux host, which keeps its connection, and stays on the home.
        compose.onNode(hasText("mac") and hasClickAction()).performClick()
        compose.awaitThat { live(m, mac) }
        compose.assertStaysHome(m, ms = 500)
        assertEquals(linuxClient, client(m, linux))
        assertEquals(
            setOf(mac.host.id, linux.host.id),
            HostStore(compose.activity).connectedHosts(m.hosts.value.map { it.id }).toSet(),
        )
    }

    /**
     * A host whose connection fails says why under its name and offers Retry now; the other host is
     * untouched, and the failure does not take the app to the terminal.
     */
    @Test
    fun aHostThatFailsOffersRetryAndTheOtherIsUntouched() {
        linux.rex.refuse("session.bootstrap", "the server is busy")
        val app = freshApp()
        val store = mac.saveFor(app)
        store.upsert(linux.host)
        store.setConnectedHosts(listOf(mac.host.id, linux.host.id))
        val m = launchedModel(compose, app)
        model = m
        compose.setContent { RexPocketApp(m) }
        compose.awaitThat { live(m, mac) && m.hostStates.value[linux.host.id]?.problem != null }
        // Asked afresh each time: a node collection keeps the nodes its first fetch found, here none.
        fun retry() = compose.onAllNodes(hasText(string(R.string.action_retry_now)) and hasClickAction())
        // The home says so once the problem has held for 2.5 s (rememberSettledProblem), a wait on
        // the test's clock, which only moves when the test moves it.
        compose.awaitThat {
            compose.mainClock.advanceTimeBy(500)
            retry().fetchSemanticsNodes().isNotEmpty()
        }
        compose.assertStaysHome(m, ms = 500)
        assertTrue(live(m, mac))
        // Retry now is clicked once, while Rex still refuses, and a failed click fails the test: the
        // host coming up on its own backoff would otherwise pass for Retry working. The click must
        // reach Rex as a new attempt; once Rex answers, the host is live.
        val attempts = { linux.rex.calls.count { it.startsWith("session.bootstrap") } }
        val before = attempts()
        retry()[0].performClick()
        compose.awaitThat {
            compose.mainClock.advanceTimeBy(500)
            attempts() > before
        }
        linux.rex.allow("session.bootstrap")
        compose.awaitThat {
            compose.mainClock.advanceTimeBy(500)
            live(m, linux)
        }
        assertTrue(live(m, mac))
    }

    /**
     * A host's sheet follows its connection while it is open: Disconnect is there while the host is
     * live and goes once it is dropped; New session stays, as the host can still be asked for one.
     */
    @Test
    fun theHostSheetFollowsItsConnection() {
        val m = start()
        more(0).performClick()
        compose.waitForIdle()
        val disconnect = compose.onAllNodes(hasText(string(R.string.action_disconnect)) and hasClickAction())
        assertEquals(1, disconnect.fetchSemanticsNodes().size)
        compose.runOnUiThread { m.disconnect(mac.host.id) }
        compose.awaitThat { mac.host.id !in m.hostStates.value }
        assertTrue(disconnect.fetchSemanticsNodes().isEmpty())
        compose.onAllNodesWithText(string(R.string.action_edit_host)).assertCountEquals(1)
        assertFalse(mac.host.id in m.hostStates.value)
    }
}
