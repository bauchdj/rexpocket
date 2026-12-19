package me.leaver.rexpocket.alerts

import me.leaver.rexpocket.core.BlockInfo
import me.leaver.rexpocket.core.ListedSession
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.ProgramRecord
import me.leaver.rexpocket.core.SeenCheck
import me.leaver.rexpocket.core.SessionView
import me.leaver.rexpocket.core.WindowInfo
import me.leaver.rexpocket.core.needsYouSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What the home screen widget keeps and shows: its stored counts, read back by a widget that is
 * drawn long after they were written, and the counts themselves, which are the Activity view's.
 */
class HomeWidgetTest {
    private fun record(state: String, id: String = "") =
        ProgramRecord(id = id, state = state, kind = null, app = "pi", title = null, msg = null, progress = null)

    /** One session with a tab per entry of [panes]: the tab "tab-N" has the pane "pane-N" and its reports. */
    private fun host(vararg panes: List<ProgramRecord>): PocketState {
        val windows = panes.indices.map { i ->
            WindowInfo(id = "tab-$i", label = "tab-$i", focusedBlockId = "pane-$i", zoomedBlockId = null, blocks = listOf(BlockInfo("pane-$i", "pane-$i", null, null, null)))
        }
        return PocketState(
            sessions = listOf(ListedSession("s", "work")),
            views = mapOf("s" to SessionView(revision = 1, sessionId = "s", label = "work", activeWindowId = "tab-0", windows = windows)),
            records = panes.indices.associate { "pane-$it" to panes[it] },
        )
    }

    private val nothingSeen: SeenCheck = { _, _ -> false }
    private val everythingSeen: SeenCheck = { _, _ -> true }

    @Test
    fun aSnapshotReadsBackAsWritten() {
        val snap = WidgetSnapshot(1_700_000_000_000L, live = true, listOf(WidgetHost("mac", 2, 1, 1, 3), WidgetHost("pi", 0, 0, 0, 0)))
        assertEquals(snap, WidgetSnapshot.parse(snap.toJson()))
    }

    @Test
    fun aSnapshotThatIsNotOneReadsAsNone() {
        assertNull(WidgetSnapshot.parse(null))
        assertNull(WidgetSnapshot.parse("not json"))
    }

    @Test
    fun aSnapshotMissingPartsReadsWithTheirDefaults() {
        assertEquals(WidgetSnapshot(0L, live = false, emptyList()), WidgetSnapshot.parse("{}"))
        // A host entry that is not an object is left out; one with only a name has no counts.
        assertEquals(listOf(WidgetHost("mac", 0, 0, 0, 0)), WidgetSnapshot.parse("""{"hosts": [1, {"name": "mac"}]}""")?.hosts)
    }

    @Test
    fun theCountsAreTheActivityViewsGroups() {
        val state = host(
            listOf(record("blocked")),
            listOf(record("error")),
            listOf(record("done")),
            listOf(record("working")),
            listOf(record("working")),
            // Idle is never news: no count has it.
            listOf(record("idle")),
        )
        assertEquals(WidgetHost("mac", blocked = 1, failed = 1, done = 1, working = 2), widgetCounts("mac", state, nothingSeen))
    }

    @Test
    fun aDoneOrFailedReportThatWasSeenIsNoLongerCounted() {
        val state = host(listOf(record("blocked")), listOf(record("error")), listOf(record("done")), listOf(record("working")))
        assertEquals(WidgetHost("mac", blocked = 1, failed = 0, done = 0, working = 1), widgetCounts("mac", state, everythingSeen))
    }

    @Test
    fun aTabIsCountedOnceByItsMostPressingReport() {
        // The root works while a child finished: the tab is Done, as the Activity view lists it, not also Working.
        val state = host(listOf(record("working", id = "root"), record("done", id = "child")))
        assertEquals(WidgetHost("mac", blocked = 0, failed = 0, done = 1, working = 0), widgetCounts("mac", state, nothingSeen))
    }

    @Test
    fun blockedFailedAndDoneAddUpToTheHomesNeedsYou() {
        val state = host(listOf(record("blocked")), listOf(record("error")), listOf(record("done")), listOf(record("working")))
        val counts = widgetCounts("mac", state, nothingSeen)
        assertEquals(needsYouSections(state, nothingSeen).sumOf { it.items.size }, counts.blocked + counts.failed + counts.done)
    }
}
