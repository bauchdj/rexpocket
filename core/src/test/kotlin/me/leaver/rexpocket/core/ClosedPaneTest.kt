package me.leaver.rexpocket.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A pane on the phone's screen that closes - on the desktop, from another client, or because its
 * program exited - is a note to show, not an error and not a jump to the session list. The view
 * has already moved on to what Rex shows; the screen holds that back until the person leaves.
 */
class ClosedPaneTest {
    @Test
    fun aPaneClosedOnTheDesktopIsANoteNotAnError(): Unit = withRex { rex, session ->
        assertEquals("block:1", session.state.value.view?.focusedBlock()?.id)

        rex.closeFromDesktop("session:1", "block:1")
        val closed = session.awaitState { it.closed != null }.closed
        assertEquals(ClosedPane("session:1", "block:1", tabClosed = false), closed)
        // The view has moved to the pane that is left; the screen holds it back behind the note.
        assertEquals("block:2", session.state.value.view?.focusedBlock()?.id)
        assertNull("a closed pane is not an error", session.state.value.notice)

        // Moving on shows the pane that is left, as the phone's own place.
        session.leaveClosedPane()
        assertNull(session.state.value.closed)
        assertEquals("block:2", session.state.value.view?.focusedBlock()?.id)
    }

    @Test
    fun theNoteSaysWhenTheProgramExitedAndWithWhatCode(): Unit = withRex { rex, session ->
        // Rex tells child_exited before the pane's block_closed.
        rex.closeFromDesktop("session:1", "block:1", exitCode = 3)
        val closed = session.awaitState { it.closed != null }.closed
        assertEquals(ClosedPane("session:1", "block:1", tabClosed = false, exit = PaneExit(3, "exit status 3")), closed)
    }

    @Test
    fun theNoteLearnsWhyWhenTheExitComesAfterIt(): Unit = withRex { rex, session ->
        rex.closeFromDesktop("session:1", "block:1")
        assertNull(session.awaitState { it.closed != null }.closed?.exit)

        rex.exitFromDesktop("session:1", "block:1", 2)
        val closed = session.awaitState { it.closed?.exit != null }.closed
        assertEquals(PaneExit(2, "exit status 2"), closed?.exit)
    }

    @Test
    fun aPaneThePhoneClosesItselfMovesOnWithoutANote(): Unit = withRex { _, session ->
        session.closeBlock("block:1")
        session.awaitState { it.view?.focusedBlock()?.id == "block:2" }
        delay(300)
        assertNull("closed by this phone, so nothing to explain", session.state.value.closed)
        assertNull(session.state.value.notice)
    }

    @Test
    fun aPaneThatIsNotOnScreenClosesWithoutANote(): Unit = withRex { rex, session ->
        rex.closeFromDesktop("session:1", "block:2")
        session.awaitState { it.view?.allBlocks()?.map { b -> b.id } == listOf("block:1") }
        delay(300)
        assertNull(session.state.value.closed)
        assertEquals("block:1", session.state.value.view?.focusedBlock()?.id)
    }

    @Test
    fun theLastPaneClosedOnTheDesktopLeavesTheNoteUntilThePersonMovesOn(): Unit = withRex(
        sessions = mapOf("session:1" to listOf("block:1")),
    ) { rex, session ->
        rex.closeFromDesktop("session:1", "block:1")
        val state = session.awaitState { it.closed != null }
        assertEquals("block:1", state.closed?.blockId)
        // Nothing is left to show, and the session stays the active one until the person leaves.
        assertNull(state.view?.focusedBlock())
        assertEquals("session:1", state.activeSessionId)

        session.leaveClosedPane()
        assertNull(session.state.value.closed)
    }

    @Test
    fun aSessionEndedWhileTheNoteIsUpTakesTheNoteWithIt(): Unit = withRex { rex, session ->
        rex.closeFromDesktop("session:1", "block:1")
        session.awaitState { it.closed != null }

        rex.destroyUnopenedSession("session:1")
        val state = session.awaitState { it.sessions.isEmpty() }
        assertNull(state.closed)
        assertNull(state.activeSessionId)
    }

    @Test
    fun aPaneThatClosedWhileTheConnectionWasDownIsANoteWhenItComesBack(): Unit = withRex { rex, session ->
        rex.dropControl()
        rex.closeFromDesktop("session:1", "block:1")
        val closed = withTimeout(15_000) { session.state.first { it.closed != null } }.closed
        assertEquals("block:1", closed?.blockId)
        assertEquals("block:2", session.state.value.view?.focusedBlock()?.id)
    }

    private fun withRex(
        sessions: Map<String, List<String>> = mapOf("session:1" to listOf("block:1", "block:2")),
        body: suspend (FakeRexForClose, PocketSession) -> Unit,
    ): Unit = runBlocking {
        FakeRexForClose(sendBlockClosedEvent = true, initialSessions = sessions).use { rex ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val session = PocketSession(rex.endpoint)
            try {
                session.start(scope)
                withTimeout(5_000) { session.awaitReady() }
                body(rex, session)
            } finally {
                session.stop()
                scope.cancel()
            }
        }
    }

    private suspend fun PocketSession.awaitState(ok: (PocketState) -> Boolean): PocketState =
        withTimeout(5_000) { state.first { ok(it) } }
}
