package me.leaver.rexpocket.ui

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.ClosedPane
import me.leaver.rexpocket.core.PocketSession
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.UploadPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The terminal's ⋮ menu as the person reads it, top to bottom: the pane's rows (split, Find,
 * rename, Insert path, and Close pane once the tab has another), what it shows (copy, share), the
 * tab's (new, rename, text size, mute, close) and Full screen. What the key bar carries is not
 * repeated while the bar is on screen; without it the palette, Paste and Send a file follow. Which
 * rows show follows the screen - a pane on screen, how many panes the tab has, the key bar, an
 * upload - and not who holds the pane: Release and Take over are the palette's and the chip's.
 */
@RunWith(AndroidJUnit4::class)
class TermMenuTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // The terminal pane is drawn by libghostty.
    @Before
    fun needsGhostty() = assumeTrue("libghostty is not built for this computer", ghosttyLoads())

    private fun string(id: Int) = compose.activity.getString(id)

    private val acts = mutableListOf<suspend PocketSession.() -> Unit>()

    private fun open(state: PocketState, model: RexViewModel = termModel()): List<SheetLine> {
        compose.setContent { TermOnModel(model, state, onAct = { acts += it }) }
        compose.waitForIdle()
        openMenu()
        return compose.sheetLines()
    }

    private fun openMenu() {
        compose.onNodeWithContentDescription(string(R.string.action_more)).performClick()
        compose.waitForIdle()
    }

    /** True where the phone has a keyboard on the desk, which takes the key bar away unless it is kept. */
    private fun deskKeyboard(): Boolean {
        val configuration = compose.activity.resources.configuration
        return configuration.keyboard == Configuration.KEYBOARD_QWERTY &&
            configuration.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
    }

    /** The text size row's caption, whose size and grid ("100% · 52×30") are the pane's and not the menu's. */
    private val sizeCaption get() = "# " + string(R.string.text_size_row)

    /**
     * The lines as they read, the size row as its caption alone. Reset, which sits on the size row's
     * line, is left out: [resetLine] has it.
     */
    private fun texts(lines: List<SheetLine>) = lines
        .filter { it.text != string(R.string.text_size_reset) }
        .map { if (it.text.startsWith(sizeCaption)) sizeCaption else it.text }

    private fun resetLine(lines: List<SheetLine>) = lines.single { it.text == string(R.string.text_size_reset) }

    /** The rows of a pane alone in its tab, with the key bar on screen. */
    private fun onePane() = listOf(
        string(R.string.menu_split_right),
        string(R.string.menu_split_below),
        string(R.string.find_title),
        string(R.string.menu_rename_pane),
        string(R.string.insert_path),
        string(R.string.menu_copy_output),
        string(R.string.menu_share_output),
        string(R.string.menu_new_tab),
        string(R.string.menu_rename_tab),
        // The tab's text size: its name and size as one line, − and + (marks only), and Reset,
        // which waits while the size is the default.
        sizeCaption,
        string(R.string.menu_mute_tab),
        string(R.string.menu_close_tab),
        string(R.string.action_full_screen),
    )

    /** What the key bar's own keys leave to the menu once the bar is gone: the palette, Paste and Send a file. */
    private fun withoutKeyBar(rows: List<String>) =
        rows + listOf(string(R.string.command_palette), string(R.string.key_paste), string(R.string.upload_attach))

    @Test
    fun `a pane alone in its tab has no Close pane since it would close the tab`() {
        // One pane: Close tab already says it.
        val lines = open(liveState())
        assertEquals(onePane(), texts(lines))
        assertFalse("Reset waits while the size is the default", resetLine(lines).enabled)
    }

    @Test
    fun `a split tab adds Close pane to the pane rows held by the phone or not`() {
        val tab = tabOf(testPane("left"), testPane("right"))
        val expected = onePane().toMutableList()
        expected.add(expected.indexOf(string(R.string.insert_path)) + 1, string(R.string.menu_close_pane))
        var state by mutableStateOf(liveState(tab))
        val model = termModel()
        compose.setContent { TermOnModel(model, state) }
        compose.waitForIdle()
        openMenu()
        assertEquals(expected, texts(compose.sheetLines()))

        // Handed back to the desk while the menu is open: the same rows.
        state = liveState(tab, released = true)
        compose.waitForIdle()
        assertEquals(expected, texts(compose.sheetLines()))
    }

    @Test
    fun `a row reaches the session`() {
        open(liveState())
        compose.onNode(hasText(string(R.string.menu_new_tab)) and hasAnyAncestor(hasTestTag(ACTION_SHEET_TAG))).performClick()
        compose.waitForIdle()
        assertEquals("New tab went to the session", 1, acts.size)
    }

    @Test
    fun `a closed pane leaves only what needs no pane and the rows of the key bar gone with it`() {
        val state = liveState().copy(closed = ClosedPane(TEST_SESSION, "block:gone", tabClosed = false))
        assertEquals(
            listOf(
                string(R.string.menu_split_right),
                string(R.string.menu_split_below),
                string(R.string.action_full_screen),
                // The key bar goes with the pane, so its palette and Paste come to the menu. Send a
                // file does not: there is nothing to send it to.
                string(R.string.command_palette),
                string(R.string.key_paste),
            ),
            texts(open(state)),
        )
    }

    @Test
    fun `with the key bar gone the menu carries its palette and Paste and Send a file`() {
        // The key bar is off while the phone has a keyboard on the desk, as the emulator reports.
        assumeTrue("the phone has no desk keyboard", deskKeyboard())
        val lines = open(liveState(), termModel(keyBar = false))
        assertEquals(withoutKeyBar(onePane()), texts(lines))
    }

    @Test
    fun `Send a file leaves the menu while a file is on its way and comes back after`() {
        assumeTrue("the phone has no desk keyboard", deskKeyboard())
        val model = termModel(keyBar = false)
        var upload by mutableStateOf<UploadStatus?>(null)
        compose.setContent { TermOnModel(model, liveState(), upload = upload) }
        compose.waitForIdle()
        openMenu()
        val idle = texts(compose.sheetLines())
        assertTrue(string(R.string.upload_attach) in idle)

        // A file starts on its way while the menu is open: nothing else moves.
        upload = UploadStatus("notes.txt", UploadPhase.Sending, sent = 1, total = 4)
        compose.waitForIdle()
        assertEquals(idle - string(R.string.upload_attach), texts(compose.sheetLines()))

        upload = UploadStatus("notes.txt", UploadPhase.Done, sent = 4, total = 4)
        compose.waitForIdle()
        assertEquals(idle, texts(compose.sheetLines()))
    }
}
