package me.leaver.rexpocket.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Probe (not for queue): what PocketSessionTest.aReleasedPaneStaysReleasedWhenItIsShownAgain met in
 * rex-real run 51151799161. A watch cancelled while its pane's session.own_block is unanswered
 * retires the phone's client (a new client id); cancelled once the phone owns the pane, it does not.
 */
class CancelUnderClaimProbeTest {
    @Test
    fun aWatchCancelledWhileItsClaimIsUnansweredRetiresTheClient() = probe(waitForOwning = false) { mine, after ->
        assertNotEquals("the client after a cancel under an unanswered own_block", mine, after)
    }

    @Test
    fun aWatchCancelledOnceThePhoneOwnsThePaneKeepsTheClient() = probe(waitForOwning = true) { mine, after ->
        assertEquals("the client after a cancel once owning", mine, after)
    }

    private fun probe(waitForOwning: Boolean, check: (String?, String?) -> Unit) = runBlocking {
        val rex = ScriptedRex()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = PocketSession(rex.endpoint)
        try {
            session.start(scope, preferredSessionId = null)
            withTimeout(15_000) { session.awaitReady() }
            session.setSize(52, 21, 8, 16)
            session.createShell("probe")
            val mine = session.state.value.clientId
            val block = withTimeout(15_000) {
                var id: String? = null
                while (id == null) {
                    id = session.state.value.view?.focusedBlock()?.id
                    if (id == null) delay(50)
                }
                id
            }
            rex.slow("session.own_block", 1_500)
            val watch = scope.launch { session.watchPane(block).collect { } }
            if (waitForOwning) {
                withTimeout(15_000) { while (!session.state.value.owning) delay(20) }
            } else {
                delay(500)
                assertTrue("own_block answered already", !session.state.value.owning)
            }
            watch.cancel()
            rex.fast("session.own_block")
            delay(3_000)
            withTimeout(15_000) { while (session.state.value.phase != Phase.Live) delay(50) }
            println("PROBE calls: " + rex.calls.filter { it.startsWith("session.own_block") })
            println("PROBE client before ${mine}, after ${session.state.value.clientId}")
            check(mine, session.state.value.clientId)
        } finally {
            session.stop()
            scope.cancel()
            rex.close()
        }
    }
}
