package me.leaver.rexpocket.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * `session.bootstrap` attaches the session it chose and sends its view. Going back to that tab at
 * launch used to attach it a second time: one round trip more on every start.
 */
class TrustBootstrapTest {
    @Test
    fun aSessionTheBootstrapChoseIsNotAttachedAgainButAnotherIs() = runBlocking {
        val rex = ScriptedRex()
        val desk = Desk(rex.endpoint)
        val phone = PocketSession(rex.endpoint)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            desk.connect()
            val (first, _) = desk.newSession(tabs = 1)
            val (second, _) = desk.newSession(tabs = 1)
            phone.start(scope, preferredSessionId = second)
            withTimeout(15_000) { phone.awaitReady() }
            // The desk attached each session it made, which Rex counts too: count what the phone adds.
            fun attaches(sid: String) = rex.calls.count { it == "session.attach $sid" }
            val attachedBefore = attaches(first) to attaches(second)

            phone.openSession(second, trustBootstrap = true)
            assertEquals("session.attach after the bootstrap that chose it", attachedBefore.second, attaches(second))
            assertEquals(second, phone.state.value.activeSessionId)
            assertNotNull(phone.state.value.view?.focusedBlock())

            phone.openSession(first, trustBootstrap = true)
            assertEquals("a session the bootstrap did not choose is attached", attachedBefore.first + 1, attaches(first))
            assertEquals(first, phone.state.value.activeSessionId)
        } finally {
            phone.stop()
            scope.cancel()
            desk.close()
            rex.close()
        }
    }
}
