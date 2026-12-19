package me.leaver.rexpocket.ui

import me.leaver.rexpocket.core.ActivityGroup
import me.leaver.rexpocket.core.BlockInfo
import me.leaver.rexpocket.core.ListedSession
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.ProgramRecord
import me.leaver.rexpocket.core.SeenCheck
import me.leaver.rexpocket.core.SessionView
import me.leaver.rexpocket.core.WindowInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActivityListTest {
    private fun window(id: String, vararg blocks: String) = WindowInfo(
        id = id,
        label = id,
        focusedBlockId = blocks.firstOrNull(),
        zoomedBlockId = null,
        blocks = blocks.map { BlockInfo(it, it, null, null, null) },
    )

    private fun record(state: String, id: String = "", msg: String? = null) =
        ProgramRecord(id = id, state = state, kind = null, app = "pi", title = null, msg = msg, progress = null)

    /** One session with a tab per entry of [panes]: the tab "tab-N" has the pane "pane-N" and its reports. */
    private fun host(vararg panes: List<ProgramRecord>): PocketState {
        val windows = panes.indices.map { window("tab-$it", "pane-$it") }
        return PocketState(
            sessions = listOf(ListedSession("s", "work")),
            views = mapOf("s" to SessionView(revision = 1, sessionId = "s", label = "work", activeWindowId = "tab-0", windows = windows)),
            records = panes.indices.associate { "pane-$it" to panes[it] },
        )
    }

    private val nothingSeen: SeenCheck = { _, _ -> false }
    private val everythingSeen: SeenCheck = { _, _ -> true }

    private fun tabs(sections: List<me.leaver.rexpocket.core.ActivitySection>) =
        sections.map { section -> section.group to section.items.map { it.window.id } }

    @Test
    fun `an unknown or missing filter name is All`() {
        assertEquals(HomeFilter.All, HomeFilter.of(null))
        assertEquals(HomeFilter.All, HomeFilter.of("Everything"))
        HomeFilter.entries.forEach { assertEquals(it, HomeFilter.of(it.name)) }
    }

    @Test
    fun `needs you lists blocked failed and unseen done tabs and not working or idle ones`() {
        val state = host(
            listOf(record("working")),
            listOf(record("blocked")),
            listOf(record("done")),
            listOf(record("error")),
            listOf(record("idle")),
        )

        assertEquals(
            listOf(
                ActivityGroup.Waiting to listOf("tab-1"),
                ActivityGroup.Failed to listOf("tab-3"),
                ActivityGroup.Done to listOf("tab-2"),
            ),
            tabs(filterSections(state, HomeFilter.NeedsYou, nothingSeen)),
        )
    }

    @Test
    fun `needs you drops done and failed reports that were seen but not a blocked one`() {
        val state = host(listOf(record("blocked")), listOf(record("done")), listOf(record("error")))

        assertEquals(
            listOf(ActivityGroup.Waiting to listOf("tab-0")),
            tabs(filterSections(state, HomeFilter.NeedsYou, everythingSeen)),
        )
    }

    @Test
    fun `running keeps a working tab whatever else it has and one list for them all`() {
        val state = host(
            listOf(record("working")),
            listOf(record("working", id = "root"), record("done", id = "child")),
            listOf(record("done")),
        )

        assertEquals(
            listOf(ActivityGroup.Running to listOf("tab-0", "tab-1")),
            tabs(filterSections(state, HomeFilter.Running, nothingSeen)),
        )
    }

    @Test
    fun `a working pane with a seen done report is still running and no longer needs you`() {
        val state = host(listOf(record("working", id = "root"), record("done", id = "child")))
        val childSeen: SeenCheck = { _, record -> record.id == "child" }

        assertEquals(listOf("tab-0"), filterSections(state, HomeFilter.Running, childSeen).single().items.map { it.window.id })
        assertEquals(emptyList<Any>(), filterSections(state, HomeFilter.NeedsYou, childSeen))
    }

    @Test
    fun `nothing reporting gives no sections in any filter`() {
        val state = host(emptyList())

        HomeFilter.entries.forEach { assertEquals(emptyList<Any>(), filterSections(state, it, nothingSeen)) }
    }

    @Test
    fun `activity leaves out a seen idle tab until include idle is on`() {
        val state = host(listOf(record("working")), listOf(record("idle")))

        assertEquals(
            listOf(ActivityGroup.Running to listOf("tab-0")),
            tabs(filterSections(state, HomeFilter.Activity, everythingSeen, ActivityPrefs())),
        )
        assertEquals(
            listOf(ActivityGroup.Running to listOf("tab-0"), ActivityGroup.Idle to listOf("tab-1")),
            tabs(filterSections(state, HomeFilter.Activity, everythingSeen, ActivityPrefs(includeIdle = true))),
        )
    }

    @Test
    fun `include idle never reads a mark and without it only the seen ones are left out`() {
        val seen = { block: String, _: ProgramRecord -> block == "pane-1" }

        assertEquals(false, ActivityPrefs(includeIdle = true).idle(seen)("pane-1", record("idle")))
        assertEquals(true, ActivityPrefs().idle(seen)("pane-1", record("idle")))
        assertEquals(false, ActivityPrefs().idle(seen)("pane-0", record("idle")))
    }

    @Test
    fun `hidden idle counts the seen idle tabs across hosts and is zero with include idle`() {
        val one = host(listOf(record("idle")), listOf(record("idle")), listOf(record("working")))
        val other = host(listOf(record("idle")))
        val seenFirstPane: SeenCheck = { block, _ -> block == "pane-0" }
        val hosts = listOf(one to seenFirstPane, other to seenFirstPane)

        assertEquals(2, hiddenIdle(hosts, ActivityPrefs()))
        assertEquals(0, hiddenIdle(hosts, ActivityPrefs(includeIdle = true)))
    }

    @Test
    fun `a session chip says the most pressing state of its tabs and none for quiet ones`() {
        val state = host(listOf(record("working")), listOf(record("blocked")), emptyList())
        val tabs = state.views.getValue("s").windows

        assertEquals(ActivityGroup.Waiting, sessionChip(tabs, state, nothingSeen))
        assertEquals(ActivityGroup.Running, sessionChip(listOf(tabs[0], tabs[2]), state, nothingSeen))
        assertNull(sessionChip(listOf(tabs[2]), state, nothingSeen))
    }

    @Test
    fun `the first line of a message is its first line with something on it`() {
        assertEquals("Apply 3 edits?", firstLine("\n  Apply 3 edits?  \nmore"))
        assertNull(firstLine("  \n"))
        assertNull(firstLine(null))
    }
}
