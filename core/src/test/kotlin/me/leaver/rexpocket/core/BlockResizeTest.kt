package me.leaver.rexpocket.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Each pane is sized by the program that made its block. Rex 1.1.0 (API revision 64) refuses
 * `com.superlogical.terminal.resize` for a Viewer or a File browser with 409 `conflict`, so those
 * panes kept the size they started with (80 columns, cut at the phone's 56: preview run 51110887694).
 * A Rex up to 1.0.1, whose panes are all terminals, keeps the terminal's resize.
 */
class BlockResizeTest {
    @Test
    fun aViewerIsSizedWithTheViewersResize() = sizedWith(VIEWER, "com.superlogical.viewer.resize")

    @Test
    fun aFileBrowserIsSizedWithItsOwnResize() = sizedWith(BROWSER, "com.superlogical.fs.resize")

    @Test
    fun aShellOnTheNewerRexKeepsTheTerminalsResize() = sizedWith(null, ScriptedRex.TERMINAL_RESIZE)

    /** The pinned Rex (revision 19): a shell is sized as it always was. */
    @Test
    fun aShellOnThePinnedRexKeepsTheTerminalsResize() = sizedWith(null, ScriptedRex.TERMINAL_RESIZE, ScriptedRex.API_REVISION)

    /**
     * The phone opens a session whose pane is a block of [flavor] (a shell when null) on a Rex of
     * [revision], takes it, and must size it to its 60x20 with [method].
     */
    private fun sizedWith(flavor: String?, method: String, revision: Int = PREVIEW_REVISION) {
        val world = FakeRexUnderTest(ScriptedRex(serverRevision = revision))
        Scenario.run(world) {
            val (sid, tabs) = desk.newSession(tabs = 1)
            val block = tabs[0].second
            flavor?.let { world.rex.flavor(block, it) }
            openSession(sid)
            showsAndHolds(sid, block)
            val want = ScriptedRex.PaneSize(block, 60, 20, method)
            withTimeoutOrNull(10_000) { while (want !in world.rex.sizes) delay(20) }
            assertEquals("the sizes the phone set (${describe()})", listOf(want), world.rex.sizes.filter { it.block == block }.distinct())
        }
    }

    private companion object {
        const val PREVIEW_REVISION = 64
        const val VIEWER = "com.superlogical.viewer.file"
        const val BROWSER = "com.superlogical.fs.browser"
    }
}
