package me.leaver.rexpocket.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The order of sessions and tabs is Rex's, one for every client: the phone moves a session or a tab
 * with `session.move` and `session.move_window`, and follows the order Rex then announces.
 */
class OrderTest {
    private val order = listOf("a", "b", "c")

    @Test
    fun aPlaceIsTheIdTheItemIsThenJustBefore() {
        assertEquals("c", placement(order, "a", 1)?.before)
        assertEquals("a", placement(order, "c", 0)?.before)
        assertEquals("b", placement(order, "c", 1)?.before)
        // The end is no before at all.
        assertNull(placement(order, "a", 2)!!.before)
        assertNull(placement(order, "a", Int.MAX_VALUE)!!.before)
        assertEquals("a", placement(order, "b", Int.MIN_VALUE)?.before)
    }

    @Test
    fun noMoveIsAskedForWhereTheItemAlreadyIsOrIsUnknown() {
        assertNull(placement(order, "b", 1))
        assertNull(placement(order, "c", Int.MAX_VALUE))
        assertNull(placement(order, "a", -3))
        assertNull(placement(order, "missing", 0))
        assertNull(placement(emptyList(), "a", 0))
    }

    @Test
    fun aMoveEventReordersAListTheWayRexDid() {
        assertEquals(listOf("c", "a", "b"), order.movedBefore("c", "a") { it })
        assertEquals(listOf("b", "c", "a"), order.movedBefore("a", null) { it })
        assertEquals(listOf("a", "c", "b"), order.movedBefore("c", "b") { it })
        // Nothing to do, or nothing known.
        assertEquals(order, order.movedBefore("a", "a") { it })
        assertEquals(order, order.movedBefore("missing", "a") { it })
        assertEquals(order, order.movedBefore("a", "missing") { it })
    }

    private fun threeSessions() = linkedMapOf(
        "s1" to tabs("s1"),
        "s2" to tabs("s2"),
        "s3" to tabs("s3"),
    )

    private fun tabs(sid: String) = MutableList(3) { n -> FakeWindow("$sid:w${n + 1}", "tab ${n + 1}", mutableListOf("$sid:b${n + 1}")) }

    private fun withPhone(body: suspend (FakeMultiSessionRex, PocketSession) -> Unit): Unit = runBlocking {
        FakeMultiSessionRex(threeSessions()).use { rex ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val session = PocketSession(rex.endpoint)
            try {
                session.start(scope)
                withTimeout(5_000) {
                    session.state.first { st -> st.phase == Phase.Live && listOf("s1", "s2", "s3").all { it in st.views } }
                }
                body(rex, session)
            } finally {
                session.stop()
                scope.cancel()
            }
        }
    }

    private suspend fun PocketSession.awaitSessions(want: List<String>) {
        withTimeout(5_000) { state.first { st -> st.sessions.map { it.id } == want } }
    }

    @Test
    fun thePhoneMovesASessionInRexsOrder(): Unit = withPhone { rex, session ->
        session.moveSession("s1", 1)
        session.awaitSessions(listOf("s2", "s1", "s3"))
        assertEquals("s1", rex.movedSessions.single().getString("session_id"))
        assertEquals("s3", rex.movedSessions.single().getString("before_session_id"))

        session.moveSession("s3", 0)
        session.awaitSessions(listOf("s3", "s2", "s1"))

        // To the end, which Rex takes as no before_session_id.
        session.moveSession("s3", Int.MAX_VALUE)
        session.awaitSessions(listOf("s2", "s1", "s3"))
        assertEquals(false, rex.movedSessions.last().has("before_session_id"))

        // Where it already is: no call at all.
        val asked = rex.movedSessions.size
        session.moveSession("s3", Int.MAX_VALUE)
        assertEquals(asked, rex.movedSessions.size)
    }

    @Test
    fun thePhoneMovesATabOfASessionItHasNotOpened(): Unit = withPhone { rex, session ->
        session.moveWindow("s2", "s2:w3", 0)
        withTimeout(5_000) {
            session.state.first { st -> st.views["s2"]?.windows?.map { it.id } == listOf("s2:w3", "s2:w1", "s2:w2") }
        }
        assertEquals("s2:w1", rex.movedWindows.single().getString("before_window_id"))
        assertEquals("s2", rex.movedWindows.single().getString("session_id"))
        // The other sessions' tabs stay as they were.
        assertEquals(listOf("s1:w1", "s1:w2", "s1:w3"), session.state.value.views.getValue("s1").windows.map { it.id })

        session.moveWindow("s2", "s2:w3", Int.MAX_VALUE)
        withTimeout(5_000) {
            session.state.first { st -> st.views["s2"]?.windows?.map { it.id } == listOf("s2:w1", "s2:w2", "s2:w3") }
        }
        assertEquals(false, rex.movedWindows.last().has("before_window_id"))

        val asked = rex.movedWindows.size
        session.moveWindow("s2", "s2:w3", Int.MAX_VALUE)
        assertEquals(asked, rex.movedWindows.size)
    }
}
