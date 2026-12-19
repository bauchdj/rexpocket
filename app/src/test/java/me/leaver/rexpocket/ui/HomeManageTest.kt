package me.leaver.rexpocket.ui

import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.BlockInfo
import me.leaver.rexpocket.core.ListedSession
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.ProgramRecord
import me.leaver.rexpocket.core.SeenCheck
import me.leaver.rexpocket.core.SessionView
import me.leaver.rexpocket.core.WindowInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** What the home's Mark all as seen gathers, and how a failed sheet action is told. */
class HomeManageTest {
    private fun window(id: String, vararg blocks: String) = WindowInfo(
        id = id,
        label = id,
        focusedBlockId = blocks.firstOrNull(),
        zoomedBlockId = null,
        blocks = blocks.map { BlockInfo(it, it, null, null, null) },
    )

    private fun record(state: String) =
        ProgramRecord(id = "", state = state, kind = null, app = "pi", title = null, msg = null, progress = null)

    /** One session per entry of [sessions], each with a tab per pane; every pane has the one report of [states]. */
    private fun host(vararg sessions: Pair<String, List<Pair<String, String>>>): PocketState {
        val views = sessions.associate { (sid, panes) ->
            sid to SessionView(
                revision = 1,
                sessionId = sid,
                label = sid,
                activeWindowId = null,
                windows = panes.map { (pane, _) -> window("tab-$pane", pane) },
            )
        }
        return PocketState(
            sessions = sessions.map { ListedSession(it.first, it.first) },
            views = views,
            records = sessions.flatMap { it.second }.associate { (pane, state) -> pane to listOf(record(state)) },
        )
    }

    private val nothingSeen: (String) -> SeenCheck = { _ -> { _, _ -> false } }

    @Test
    fun `mark all as seen gathers the done and failed panes of every session of every host`() {
        val a = host("s1" to listOf("a1" to "done", "a2" to "working"), "s2" to listOf("a3" to "error"))
        val b = host("s1" to listOf("b1" to "blocked", "b2" to "done"))

        val panes = unseenByHost(listOf("a", "b"), mapOf("a" to a, "b" to b), nothingSeen)

        assertEquals(mapOf("a" to listOf("a1", "a3"), "b" to listOf("b2")), panes)
    }

    @Test
    fun `a host with nothing to mark, a host not connected and a host not asked for are left out`() {
        val quiet = host("s" to listOf("q1" to "working"))
        val news = host("s" to listOf("n1" to "done"))

        val panes = unseenByHost(listOf("quiet", "away", "news"), mapOf("quiet" to quiet, "news" to news), nothingSeen)
        assertEquals(mapOf("news" to listOf("n1")), panes)
        assertEquals(emptyMap<String, List<String>>(), unseenByHost(listOf("quiet"), mapOf("quiet" to quiet, "news" to news), nothingSeen))
    }

    @Test
    fun `a report that was seen is not gathered again`() {
        val state = host("s" to listOf("p1" to "done", "p2" to "error"))
        val seenFirst: (String) -> SeenCheck = { _ -> { block, _ -> block == "p1" } }

        assertEquals(mapOf("h" to listOf("p2")), unseenByHost(listOf("h"), mapOf("h" to state), seenFirst))
    }

    @Test
    fun `each failed action has a line that names what was not done`() {
        assertEquals(R.string.home_failed_rename, HomeAction.RenameSession("s", "x").failedText())
        assertEquals(R.string.home_failed_rename, HomeAction.RenameTab("s", "w", "x").failedText())
        assertEquals(R.string.home_failed_end, HomeAction.EndSession("s").failedText())
        assertEquals(R.string.home_failed_close, HomeAction.CloseTab("s", "w").failedText())
        assertEquals(R.string.home_failed_move, HomeAction.MoveSession("s", 1).failedText())
        assertEquals(R.string.home_failed_move, HomeAction.MoveTab("s", "w", 0).failedText())
        assertNotEquals(R.string.home_failed_end, R.string.home_failed_close)
    }
}
