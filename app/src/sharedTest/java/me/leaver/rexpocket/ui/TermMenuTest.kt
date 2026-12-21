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
import androidx.compose.ui.test.performScrollTo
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
 * The terminal's ⋮ menu as the person reads it, top to bottom: the command palette, Find and the
 * shortcuts, then the key bar's keys that act on the phone (Paste, Send a file, Insert path, the
 * keyboard, Full screen, Compose input) whatever the bar shows, then the pane's rows (split,
 * rename, and Close pane once the tab has another), what it shows (select, copy, share, and Rex's
 * Clear and Reset, each asked first), the tab's (new, rename, Status details, text size, mute,
 * close) and the session's (Sessions, rename, end), as the old release's menu had them. Which rows
 * show follows the screen - a pane on screen, how many panes the tab has, an upload - and not the
 * key bar or who holds the pane: Release and Take over are the palette's and the chip's.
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
     * line, is left out: [resetLine] has it. The keyboard row says Show or Hide as the screen
     * keyboard is, which is the device's to say, so it reads as Show.
     */
    private fun texts(lines: List<SheetLine>) = lines
        .filter { it.text != string(R.string.text_size_reset) }
        .map { if (it.text.startsWith(sizeCaption)) sizeCaption else it.text }
        .map { if (it == string(R.string.menu_hide_keyboard)) string(R.string.menu_show_keyboard) else it }

    private fun resetLine(lines: List<SheetLine>) = lines.single { it.text == string(R.string.text_size_reset) }

    /** The rows of a pane alone in its tab, the key bar on screen or not. */
    private fun onePane() = listOf(
        string(R.string.command_palette),
        string(R.string.find_title),
        string(R.string.shortcuts_title),
        string(R.string.key_paste),
        string(R.string.upload_attach),
        string(R.string.insert_path),
        string(R.string.menu_show_keyboard),
        string(R.string.action_full_screen),
        string(R.string.compose_toggle),
        string(R.string.menu_split_right),
        string(R.string.menu_split_below),
        string(R.string.menu_rename_pane),
        "# " + string(R.string.group_terminal),
        string(R.string.select_text),
        string(R.string.menu_copy_output),
        string(R.string.menu_share_output),
        string(R.string.palette_clear_terminal),
        string(R.string.palette_reset_terminal),
        string(R.string.menu_new_tab),
        string(R.string.menu_rename_tab),
        string(R.string.status_details),
        // The tab's text size: its name and size as one line, − and + (marks only), and Reset,
        // which waits while the size is the default.
        sizeCaption,
        string(R.string.menu_mute_tab),
        string(R.string.menu_close_tab),
        "# " + string(R.string.level_session),
        string(R.string.header_sessions),
        string(R.string.menu_rename_session),
        string(R.string.menu_kill_session),
    )

    @Test
    fun aPaneAloneInItsTabHasNoClosePaneSinceItWouldCloseTheTab() {
        // One pane: Close tab already says it.
        val lines = open(liveState())
        assertEquals(onePane(), texts(lines))
        assertFalse("Reset waits while the size is the default", resetLine(lines).enabled)
    }

    @Test
    fun aSplitTabAddsClosePaneToThePaneRowsHeldByThePhoneOrNot() {
        val tab = tabOf(testPane("left"), testPane("right"))
        val expected = onePane().toMutableList()
        expected.add(expected.indexOf(string(R.string.menu_rename_pane)) + 1, string(R.string.menu_close_pane))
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
    fun theMenuOffersThePaletteFirstWhileTheKeyBarIsOnScreen() {
        // The bar carries its own palette key, and the menu still opens with it: a bar arranged
        // without that key, or gone a moment later, must not take the palette with it.
        compose.setContent { TermOnModel(termModel(), liveState(), onAct = { acts += it }) }
        compose.waitForIdle()
        assertTrue("the key bar is on screen", compose.onAllNodes(hasTestTag(KEY_PILL_TAG)).fetchSemanticsNodes().isNotEmpty())
        openMenu()
        val lines = texts(compose.sheetLines())
        assertEquals(string(R.string.command_palette), lines.first())
        assertEquals(onePane(), lines)
    }

    @Test
    fun aRowReachesTheSession() {
        open(liveState())
        // The phone's rows come first now, so New tab is further down the sheet than a phone's screen.
        compose.onNode(hasText(string(R.string.menu_new_tab)) and hasAnyAncestor(hasTestTag(ACTION_SHEET_TAG))).performScrollTo().performClick()
        compose.waitForIdle()
        // New tab opens its own sheet, a blank tab or a launch template; the blank one goes to the session.
        compose.onNode(hasText(string(R.string.new_tab_blank)) and hasAnyAncestor(hasTestTag(ACTION_SHEET_TAG))).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("New tab went to the session", 1, acts.size)
    }

    @Test
    fun aClosedPaneLeavesOnlyWhatNeedsNoPane() {
        val state = liveState().copy(closed = ClosedPane(TEST_SESSION, "block:gone", tabClosed = false))
        val lines = texts(open(state))
        assertEquals(
            listOf(
                string(R.string.command_palette),
                string(R.string.shortcuts_title),
                // Paste, Send a file and the keyboard go with the pane: there is nothing to type into.
                string(R.string.action_full_screen),
                string(R.string.menu_split_right),
                string(R.string.menu_split_below),
            ),
            lines.takeWhile { !it.startsWith("# ") && it != string(R.string.menu_new_tab) },
        )
        // Nothing that acts on the pane's text; the session's rows stay.
        for (gone in listOf(R.string.select_text, R.string.palette_clear_terminal, R.string.palette_reset_terminal, R.string.key_paste)) {
            assertFalse(string(gone) in lines)
        }
        assertTrue(string(R.string.header_sessions) in lines)
    }

    @Test
    fun withTheKeyBarGoneTheMenuIsTheSame() {
        // The key bar is off while the phone has a keyboard on the desk, as the emulator reports.
        assumeTrue("the phone has no desk keyboard", deskKeyboard())
        val lines = open(liveState(), termModel(deskHides = true))
        assertTrue("the key bar is gone", compose.onAllNodes(hasTestTag(KEY_PILL_TAG)).fetchSemanticsNodes().isEmpty())
        assertEquals(onePane(), texts(lines))
    }

    @Test
    fun sendAFileLeavesTheMenuWhileAFileIsOnItsWayAndComesBackAfter() {
        val model = termModel()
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
