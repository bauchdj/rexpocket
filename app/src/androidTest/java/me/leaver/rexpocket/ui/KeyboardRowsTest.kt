package me.leaver.rexpocket.ui

import android.app.UiAutomation
import android.content.res.Configuration
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import me.leaver.rexpocket.core.Desk
import me.leaver.rexpocket.core.KeyBarMode
import me.leaver.rexpocket.core.ScreenPrefs
import me.leaver.rexpocket.core.TopBarHide
import me.leaver.rexpocket.R
import me.leaver.rexpocket.terminal.TerminalFrame
import me.leaver.rexpocket.terminal.TerminalSession
import me.leaver.rexpocket.terminal.TerminalView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.floor

/**
 * What a full-screen program gets while the screen keyboard is up, with the whole app on a ScriptedRex
 * and a real libghostty pane, on the emulator only.
 *
 * The owner's report (preview.172): with the keyboard up in nvim "the top few lines are hidden so the
 * cursor at the top, where I am typing, goes away". The pane kept the grid it was given and slid up
 * by what the keyboard covers, so a program that fills its grid lost its first lines off the top. The
 * rule now: on the alternate screen the pty's rows are the rows on screen - between the top of the
 * pane and the top of the key bar - the program's cursor and its last line are inside them, and the
 * first line is where it was. A shell keeps the old slide, and no resize is sent for it.
 *
 * The emulator reports a hardware keyboard. Cases cover both injected phone IME insets and an
 * explicitly raised real software keyboard. Each case writes a screenshot to /data/local/tmp/shots.
 */
@RunWith(AndroidJUnit4::class)
class KeyboardRowsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val desk = RexOnDesk(labels = listOf("build"))
    private lateinit var model: RexViewModel
    private lateinit var block: String
    private var statusPx = 0
    private var navPx = 0

    private val content: View get() = compose.activity.findViewById<ViewGroup>(android.R.id.content)

    @Before
    fun open() {
        assumeTrue("libghostty is not here to draw the pane", ghosttyLoads())
        compose.runOnUiThread { compose.activity.edgeToEdgeAsTheApp() }
        val app = freshApp()
        desk.saveFor(app, lastSession = desk.ids[0])
        model = launchedModel(compose, app)
        // The emulator reports a keyboard on the desk, which takes the key bar away; keep it, as on a phone.
        compose.runOnUiThread { model.setKeyBarDeskHides(false) }
        compose.setContent { RexPocketApp(model) }
        compose.awaitThat { session()?.frame() != null }
        block = desk.paneOf(desk.ids[0], 0)
        compose.awaitThat { session()?.frame() != null }
        val insets = ViewCompat.getRootWindowInsets(content)!!
        statusPx = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars()).top
        navPx = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars()).bottom
        shell("mkdir -p $SHOTS")
    }

    @After
    fun close() {
        if (!::model.isInitialized) {
            desk.close()
            return
        }
        desk.rex.release("data.connect")
        compose.runOnUiThread { model.disconnect(desk.host.id) }
        desk.close()
    }

    // ---- The screen as it is ---------------------------------------------------------------

    private fun find(view: View): TerminalView? = when (view) {
        is TerminalView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
        else -> null
    }

    private fun terminal(): TerminalView? {
        var found: TerminalView? = null
        compose.runOnUiThread { found = find(compose.activity.window.decorView) }
        return found
    }

    private fun session(): TerminalSession? = terminal()?.session

    private fun frame(): TerminalFrame = requireNotNull(session()?.frame())

    /** Where the pane's rows are on screen, and what covers them. */
    private data class Geometry(val paneTop: Int, val viewTop: Int, val viewBottom: Int, val dockTop: Int, val row: Float) {
        /** The rows between the top of the pane and the top of the key bar, which is what the person sees. */
        val visibleRows: Int get() = floor((minOf(viewBottom, dockTop) - maxOf(viewTop, paneTop)) / row).toInt()
        /** How much of the top of the view is above the pane, out of sight. */
        val slidUp: Int get() = maxOf(0, paneTop - viewTop)
    }

    /** Read layout and native rows in one main-thread turn, not on opposite sides of an inset update. */
    private fun viewport(): Pair<Geometry, TerminalFrame> {
        val pane = compose.onNodeWithTag(PANE_TAG).fetchSemanticsNode()
        val dock = compose.onNodeWithTag(DOCK_TAG).fetchSemanticsNode()
        return compose.runOnIdle {
            val view = requireNotNull(find(compose.activity.window.decorView))
            val at = IntArray(2)
            view.getLocationInWindow(at)
            Geometry(
                paneTop = pane.positionInWindow.y.toInt(),
                viewTop = at[1],
                viewBottom = at[1] + view.height,
                dockTop = dock.positionInWindow.y.toInt(),
                row = view.rowHeight,
            ) to requireNotNull(view.session?.frame())
        }
    }

    private fun geometry(): Geometry = viewport().first

    private fun describe(): String {
        val g = geometry()
        val frame = frame()
        return "pane top ${g.paneTop}, view ${g.viewTop}..${g.viewBottom}, key bar top ${g.dockTop}, row ${g.row} px = " +
            "${g.visibleRows} visible rows; grid ${frame.columns}x${frame.rows} cursor row ${frame.cursorY} alternate ${frame.alternateScreen}; " +
            "pty sizes ${desk.rex.sizes.map { "${it.columns}x${it.rows}" }}"
    }

    // ---- The program ------------------------------------------------------------------------

    /** The editor keeps its cursor above the status line when even four content rows will not fit. */
    private fun cursorRow(rows: Int): Int = minOf(3, (rows - 2).coerceAtLeast(0))

    /** What an editor draws in [rows] rows: numbered lines, a status line and a visible cursor. */
    private fun editor(rows: Int): ByteArray {
        val screen = StringBuilder("\u001b[?1049h\u001b[2J\u001b[H")
        for (r in 1 until rows) screen.append("\u001b[$r;1H").append("line $r")
        screen.append("\u001b[$rows;1H-- INSERT --").append("\u001b[${cursorRow(rows) + 1};8H")
        return screen.toString().toByteArray()
    }

    private fun send(bytes: ByteArray) = desk.rex.output(block, bytes)

    /** The rows the phone last told Rex the pane has. */
    private fun ptyRows(): Int? = desk.rex.sizes.lastOrNull { it.block == block }?.rows

    /** Waits for [condition], which reads a pane that may be replaced or resized under it: a miss is not yet. */
    private fun settled(ms: Long = 10_000, condition: () -> Boolean) =
        compose.awaitThat(ms) { runCatching(condition).getOrDefault(false) }

    /** The program redraws for each SIGWINCH it is sent, as nvim does, including one that supersedes a redraw in flight. */
    private fun redrawAfterResize(): Pair<Geometry, TerminalFrame> {
        var drawnColumns = 0
        var drawnRows = 0
        var result: Pair<Geometry, TerminalFrame>? = null
        settled {
            val current = viewport()
            val (g, rendered) = current
            val rows = rendered.rows
            if (rows < 2 || ptyRows() != rows || g.visibleRows != rows) {
                false
            } else if (drawnColumns != rendered.columns || drawnRows != rows) {
                drawnColumns = rendered.columns
                drawnRows = rows
                send(editor(rows))
                false
            } else if (rendered.alternateScreen && rendered.rowText(0).trim() == "line 1" &&
                rendered.cursorY == cursorRow(rows) && rendered.rowText(rows - 1).trim() == "-- INSERT --") {
                result = current
                true
            } else {
                false
            }
        }
        return requireNotNull(result)
    }

    private fun openEditor(): Int {
        val rows = frame().rows
        send(editor(rows))
        // Entering an editor while the IME is already up changes its size; like nvim, redraw for
        // the resulting SIGWINCH instead of waiting for a status line at the old, now missing row.
        settled { frame().alternateScreen && ptyRows() == frame().rows }
        redrawAfterResize()
        return rows
    }

    // ---- The keyboard -----------------------------------------------------------------------

    private val imePx: Int get() = (content.height * 0.4).toInt()

    private fun keyboard(up: Boolean) {
        compose.runOnUiThread { sendBars(content, shown = true, statusPx = statusPx, navPx = navPx, imePx = if (up) imePx else 0) }
        compose.waitForIdle()
    }

    private fun shell(command: String): String =
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).use { fd ->
            ParcelFileDescriptor.AutoCloseInputStream(fd).readBytes().decodeToString()
        }

    private fun shot(name: String) {
        compose.waitForIdle()
        shell("screencap -p $SHOTS/$name.png")
    }

    /** Raises the emulator's keyboard through the app; an IME gate must not silently skip its edges. */
    private fun raiseTheRealKeyboard() {
        // The emulator has a keyboard on the desk, which keeps the screen keyboard away unless asked.
        shell("settings put secure show_ime_with_hard_keyboard 1")
        if (ViewCompat.getRootWindowInsets(content)?.isVisible(WindowInsetsCompat.Type.ime()) != true) {
            compose.onNodeWithContentDescription(compose.activity.getString(R.string.key_keyboard)).performTouchInput { click() }
        }
        var up = false
        val until = System.currentTimeMillis() + 15_000
        while (!up && System.currentTimeMillis() < until) {
            compose.waitForIdle()
            up = ViewCompat.getRootWindowInsets(content)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            if (!up) Thread.sleep(200)
        }
        if (!up) {
            val focus = compose.activity.currentFocus
            throw AssertionError("the app did not raise the emulator IME; focus=${focus?.javaClass?.simpleName}, " +
                "windowFocus=${content.hasWindowFocus()}: ${shell("dumpsys input_method | grep -E 'mCurFocusedWindow|mServedView|mShowRequested|mInputShown|mServedConnecting|mCurClient|mHaveConnection|mCurAttribute'")}")
        }
    }

    /**
     * Types [marker] as the screen keyboard does and checks that it reaches the pane [target] and not
     * the pane [left]. The keyboard being up proves nothing if its keys go to the pane that was left,
     * or to no pane at all. So the view the input method serves now must be the keyboard view of the
     * pane on screen (with a keyboard on the desk the pane itself may hold the focus, and injected key
     * events would reach it while the screen keyboard types into nothing), and text committed through
     * that view's input connection, the way the input method commits it, must reach Rex for [target].
     */
    private fun assertTypingReaches(target: String, left: String, marker: String, situation: String) {
        val methods = compose.activity.getSystemService(InputMethodManager::class.java)
        var editor: TerminalImeView? = null
        var seen = ""
        try {
            settled {
                compose.runOnUiThread {
                    val focus = compose.activity.currentFocus
                    val onScreen = find(compose.activity.window.decorView)
                    val served = focus is TerminalImeView && methods.isActive(focus)
                    val ours = focus is TerminalImeView && focus.pane != null && focus.pane === onScreen
                    seen = "focus=${focus?.javaClass?.simpleName}, served by the input method=$served, its pane is the one on screen=$ours"
                    editor = (focus as? TerminalImeView)?.takeIf { served && ours }
                }
                editor != null
            }
        } catch (e: AssertionError) {
            throw AssertionError("$situation: the screen keyboard does not type into the pane on screen: $seen", e)
        }
        compose.runOnUiThread { requireNotNull(editor).onCreateInputConnection(EditorInfo()).commitText(marker, 1) }
        try {
            settled { marker in desk.rex.screenOf(target) }
        } catch (e: AssertionError) {
            throw AssertionError(
                "$situation: what was typed did not reach the pane on screen; written to it " +
                    "${desk.rex.screenOf(target).takeLast(80).quoted()}, to the pane left ${desk.rex.screenOf(left).takeLast(80).quoted()}",
                e,
            )
        }
        assertFalse("$situation: what was typed reached the pane that was left", marker in desk.rex.screenOf(left))
    }

    private fun String.quoted() = "\"" + replace("\u001b", "\\e") + "\""

    private fun rotate(landscape: Boolean) {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .setRotation(if (landscape) UiAutomation.ROTATION_FREEZE_90 else UiAutomation.ROTATION_FREEZE_0)
        val orientation = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        settled(15_000) {
            compose.activity.resources.configuration.orientation == orientation &&
                (content.width > content.height) == landscape
        }
        compose.waitForIdle()
        settled {
            compose.activity.resources.configuration.orientation == orientation &&
                (content.width > content.height) == landscape &&
                ViewCompat.getRootWindowInsets(content)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
    }

    // ---- Cases ------------------------------------------------------------------------------

    private fun assertEditorFitsAboveKeyboard() = assertRowsAreTheRowsOnScreen("keyboard up")

    /** The pty has the rows between the top of the pane and the top of the key bar, whatever is up. */
    private fun assertRowsAreTheRowsOnScreen(situation: String) {
        val (g, frame) = try {
            redrawAfterResize()
        } catch (e: AssertionError) {
            throw AssertionError("$situation: the editor did not fit the visible PTY rows: ${describe()}", e)
        }
        // Keep the geometry and completed redraw that matched, not a later grid against old bounds.
        assertEquals("$situation: the pane is not slid up: its first row is where it was (${describe()})", 0, g.slidUp)
        assertTrue("$situation: no row is under the key bar (${describe()})", g.viewBottom <= g.dockTop + 1)
        assertEquals("$situation: the grid is the rows on screen (${describe()})", g.visibleRows, frame.rows)
        assertEquals("$situation: the first line is still the top row", "line 1", frame.rowText(0).trim())
        assertEquals("$situation: the cursor is on its line (${describe()})", cursorRow(g.visibleRows), frame.cursorY)
        assertTrue("$situation: the cursor's row is on screen (${describe()})", (frame.cursorY + 1) * g.row <= minOf(g.viewBottom, g.dockTop) - maxOf(g.viewTop, g.paneTop))
        assertEquals("$situation: the last line is the last row on screen", "-- INSERT --", frame.rowText(g.visibleRows - 1).trim())
    }

    @Test
    fun aFullScreenProgramIsGivenTheRowsTheKeyboardLeaves() {
        val full = openEditor()
        keyboard(up = false)
        shot("editor-1-keyboard-down")
        keyboard(up = true)
        try {
            assertEditorFitsAboveKeyboard()
        } finally {
            shot("editor-2-keyboard-up")
        }
        assertTrue("fewer rows than the whole screen (${describe()})", geometry().visibleRows < full)
    }

    @Test
    fun threeVisibleRowsAreNotRoundedUpForThePty() {
        openEditor()
        keyboard(up = true)
        assertEditorFitsAboveKeyboard()
        val g = geometry()
        val tallImePx = imePx + (g.viewBottom - g.viewTop - g.row * 3.5f).toInt()
        compose.runOnUiThread {
            sendBars(content, shown = true, statusPx = statusPx, navPx = navPx, imePx = tallImePx)
        }
        compose.waitForIdle()
        assertRowsAreTheRowsOnScreen("three rows left by the keyboard")
        assertEquals("the keyboard leaves exactly three rows", 3, frame().rows)
        assertEquals("the pty receives those same three rows", 3, ptyRows())
    }

    @Test
    fun theGridComesBackWhenTheKeyboardGoes() {
        val full = openEditor()
        keyboard(up = true)
        assertEditorFitsAboveKeyboard()
        keyboard(up = false)
        redrawAfterResize()
        shot("editor-3-keyboard-closed-again")
        assertEquals("the pty has the whole pane again (${describe()})", full, ptyRows())
        assertEquals("the grid has it too", full, frame().rows)
        assertEquals("the pane is where it was", 0, geometry().slidUp)
        assertEquals("-- INSERT --", frame().rowText(full - 1).trim())
    }

    /**
     * The space between an editor's last row and the key bar, and the pane's margins beside it: with
     * nvim's colour scheme they are the scheme's background, not a band of the terminal's own. The
     * gap itself is only what no whole row fits in, plus the pane's 2 dp margin.
     */
    private fun assertNoBandAroundTheGrid(situation: String) {
        send(PAINT + editor(frame().rows))
        settled { frame().rowBackground(frame().rows - 1) == SCHEME }
        compose.waitForIdle()
        val (g, f) = viewport()
        val picture = compose.onNodeWithTag(PANE_TAG).captureToImage().asAndroidBitmap()
        val gridBottom = g.viewTop + (f.rows * g.row).toInt()
        val gap = g.dockTop - gridBottom
        val measured = "$situation: grid bottom $gridBottom, key bar top ${g.dockTop}, gap $gap px, row ${g.row} px (${describe()})"
        println("KeyboardRowsTest gap: $measured")
        val margin = 2 * compose.activity.resources.displayMetrics.density
        assertTrue("$situation: no whole row is left empty above the key bar: $measured", gap >= 0 && gap < g.row + margin + 2)
        fun near(pixel: Int) = maxOf(
            abs(Color.red(pixel) - Color.red(SCHEME)),
            abs(Color.green(pixel) - Color.green(SCHEME)),
            abs(Color.blue(pixel) - Color.blue(SCHEME)),
        ) <= 2
        val xs = listOf(1, picture.width / 2, picture.width - 2)
        for (y in (gridBottom - g.paneTop).coerceAtLeast(0) until picture.height) for (x in xs) {
            assertTrue("$situation: pixel $x,$y below the last row is #${Integer.toHexString(picture.getPixel(x, y))}, not the editor's background: $measured", near(picture.getPixel(x, y)))
        }
        val middle = (g.viewTop - g.paneTop) + (f.rows / 2 * g.row).toInt()
        for (x in listOf(1, picture.width - 2)) {
            assertTrue("$situation: the pane's margin at $x,$middle is #${Integer.toHexString(picture.getPixel(x, middle))}, not the editor's background: $measured", near(picture.getPixel(x, middle)))
        }
    }

    @Test
    fun theSpaceAroundAnEditorIsItsOwnBackgroundWithAndWithoutTheKeyboard() {
        compose.runOnUiThread { model.pinchHintSeen() }
        openEditor()
        keyboard(up = false)
        try {
            assertNoBandAroundTheGrid("keyboard down")
        } finally {
            shot("band-1-keyboard-down")
        }
        keyboard(up = true)
        assertEditorFitsAboveKeyboard()
        try {
            assertNoBandAroundTheGrid("keyboard up")
        } finally {
            shot("band-2-keyboard-up")
        }
    }

    @Test
    fun aShellKeepsItsGridAndShowsItsBottom() {
        // The normal screen: long output, the prompt on the last row. No resize for the keyboard.
        send((1..frame().rows * 2).joinToString("\r\n") { "output $it" }.toByteArray() + "\r\n% ".toByteArray())
        settled { frame().rowText(frame().cursorY).startsWith("%") }
        val rows = frame().rows
        // Let the first size, from the pane's own layout, reach Rex.
        Thread.sleep(500)
        compose.waitForIdle()
        val sent = desk.rex.sizes.size
        keyboard(up = true)
        // Give a resize that was going to be sent time to be.
        Thread.sleep(500)
        compose.waitForIdle()
        shot("shell-keyboard-up")
        assertEquals("the grid is whole (${describe()})", rows, frame().rows)
        assertEquals("no size was sent for the keyboard (${describe()})", sent, desk.rex.sizes.size)
        val g = geometry()
        assertTrue("the pane is shorter than its held grid (${describe()})", g.viewBottom - g.viewTop < frame().rows * g.row)
        assertTrue("the prompt's row is above the key bar (${describe()})", g.viewBottom <= g.dockTop + 1)
    }

    @Test
    fun aHeldShellKeepsItsTopCursorVisibleBeforeAndAfterClear() {
        send(((1..frame().rows * 2).joinToString("\r\n") { "output $it" } + "\r\n% ").toByteArray())
        settled { frame().rowText(frame().cursorY).startsWith("%") && ptyRows() == frame().rows }
        val rows = frame().rows
        raiseTheRealKeyboard()
        repeat(2) { step ->
            // First leave old output below the prompt; then do what the shell's `clear` does.
            send((if (step == 0) "\u001b[H\u001b[2K% " else "\u001b[2J\u001b[H% ").toByteArray())
            settled { frame().cursorY == 0 && frame().rowText(0).trim() == "%" }
            try {
                assertMainCursorVisible("clear=${step == 1}")
            } finally {
                shot(if (step == 0) "shell-13-top-cursor" else "shell-14-cleared-top-cursor")
            }
            assertTrue("the shell stays on the main screen", !frame().alternateScreen)
            assertEquals("the shell's native grid stays held", rows, frame().rows)
            assertEquals("the shell's PTY grid stays held", rows, ptyRows())
            assertTrue("the real IME stays up",
                ViewCompat.getRootWindowInsets(content)?.isVisible(WindowInsetsCompat.Type.ime()) == true)
        }
    }

    private fun assertMainCursorVisible(situation: String) {
        try {
            settled {
                val g = geometry()
                val rendered = frame()
                val cursorTop = g.viewTop + rendered.cursorY * g.row -
                    requireNotNull(terminal()).hiddenTopPx(rendered)
                cursorTop >= maxOf(g.viewTop, g.paneTop) - 1 &&
                    cursorTop + g.row <= minOf(g.viewBottom, g.dockTop) + 1
            }
        } catch (e: AssertionError) {
            throw AssertionError("held shell's cursor is clipped, $situation: ${describe()}", e)
        }
    }

    @Test
    fun aHeldShellCursorIsVisibleWithTheKeyboardInLandscape() {
        send("% ".toByteArray())
        raiseTheRealKeyboard()
        try {
            rotate(landscape = true)
            send("\u001b[2J\u001b[H% ".toByteArray())
            settled { frame().cursorY == 0 && frame().rowText(0).trim() == "%" && ptyRows() == frame().rows }
            assertMainCursorVisible("landscape")
            shot("shell-15-landscape-top-cursor")
            val rows = frame().rows
            send("\u001b[${rows};1H\u001b[2K% ".toByteArray())
            settled { frame().cursorY == rows - 1 && frame().rowText(rows - 1).trim() == "%" && ptyRows() == rows }
            assertMainCursorVisible("landscape bottom prompt")
            assertEquals("the shell's rotated grid stays held", rows, frame().rows)
            assertTrue("the shell stays in landscape", content.width > content.height)
            assertTrue("the rotated shell stays on the main screen", !frame().alternateScreen)
        } finally {
            shot("shell-16-landscape-bottom-cursor")
            InstrumentationRegistry.getInstrumentation().uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        }
    }

    @Test
    fun leavingTheEditorKeepsItsGridUntilTheKeyboardHides() {
        val full = openEditor()
        keyboard(up = true)
        assertEditorFitsAboveKeyboard()
        val editorRows = frame().rows
        send("\u001b[?1049l\r\n% ".toByteArray())
        settled { !frame().alternateScreen }
        assertEquals("the shell inherits the editor's last PTY grid", editorRows, ptyRows())
        assertEquals("and its held local grid", editorRows, frame().rows)
        assertMainCursorVisible("shell resumed from the editor")
        shot("shell-after-editor")
        keyboard(up = false)
        settled { ptyRows() == full && frame().rows == full }
        assertEquals("the grid is whole again (${describe()})", full, frame().rows)
    }

    @Test
    fun theRealKeyboardGivesTheSameRows() {
        val full = openEditor()
        raiseTheRealKeyboard()
        try {
            assertEditorFitsAboveKeyboard()
        } finally {
            shot("editor-4-real-keyboard")
        }
        assertTrue(geometry().visibleRows < full)
    }

    @Test
    fun aKeyboardOnTheDeskLeavesTheWholePane() {
        // No screen keyboard, so no inset: the editor has every row of the pane, as it always had.
        val full = openEditor()
        compose.waitForIdle()
        Thread.sleep(500)
        shot("editor-5-no-keyboard")
        val g = geometry()
        assertEquals("the grid is the pane (${describe()})", g.visibleRows, frame().rows)
        assertEquals("the pty has it (${describe()})", full, ptyRows())
        assertEquals("nothing is slid (${describe()})", 0, g.slidUp)
        assertTrue("the last row is above the key bar (${describe()})", g.viewBottom <= g.dockTop + 1)
    }

    @Test
    fun theRowsFollowTheKeyboardAcrossARotation() {
        openEditor()
        raiseTheRealKeyboard()
        try {
            assertEditorFitsAboveKeyboard()
            rotate(landscape = true)
            // Whatever room the keyboard leaves in the wider screen, the pty has exactly that.
            assertRowsAreTheRowsOnScreen("landscape")
            shot("editor-6-landscape")
            assertTrue("the keyboard stays open in landscape",
                ViewCompat.getRootWindowInsets(content)?.isVisible(WindowInsetsCompat.Type.ime()) == true)
            rotate(landscape = false)
            assertRowsAreTheRowsOnScreen("portrait again")
            shot("editor-7-portrait-again")
            assertTrue("the keyboard stays open after rotating back",
                ViewCompat.getRootWindowInsets(content)?.isVisible(WindowInsetsCompat.Type.ime()) == true)
        } finally {
            InstrumentationRegistry.getInstrumentation().uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        }
    }

    @Test
    fun eachTabGetsItsOwnRuleWithTheKeyboardUp() {
        openEditor()
        raiseTheRealKeyboard()
        assertEditorFitsAboveKeyboard()
        // The new shell owns its initial held grid; it does not inherit another pane's row count.
        val session = desk.ids[0]
        val first = block
        compose.runOnUiThread { model.openTabOn(desk.host, session, desk.tabIds(session)[1]) }
        block = desk.paneOf(session, 1)
        settled(15_000) { terminal()?.session?.frame() != null && ptyRows() != null }
        settled { !frame().alternateScreen }
        Thread.sleep(500)
        compose.waitForIdle()
        shot("editor-8-other-tab-shell")
        assertEquals("the shell's held local and PTY grids agree (${describe()})", frame().rows, ptyRows())
        assertMainCursorVisible("shell in the other tab")
        // And an editor started there, with the keyboard up, is given the rows on screen.
        openEditor()
        assertEditorFitsAboveKeyboard()
        shot("editor-9-other-tab-editor")
        assertTrue("switching tabs leaves the keyboard open",
            ViewCompat.getRootWindowInsets(content)?.isVisible(WindowInsetsCompat.Type.ime()) == true)
        assertTypingReaches(block, left = first, marker = "zqtabtyped", situation = "the other tab")
    }

    @Test
    fun theRowsAreRightAfterComingBackFromTheBackground() {
        openEditor()
        raiseTheRealKeyboard()
        assertEditorFitsAboveKeyboard()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        Thread.sleep(1_000)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        compose.awaitThat(15_000) { terminal()?.session?.frame() != null }
        Thread.sleep(1_000)
        compose.waitForIdle()
        // A reconnect may have brought the pane's picture back from Rex; the editor is drawn again if so.
        if (!frame().alternateScreen) openEditor()
        shot("editor-10-back-from-background")
        assertRowsAreTheRowsOnScreen("back from the background")
    }

    @Test
    fun theFnPanelStaysAboveTheRealKeyboardWithoutTakingFocus() {
        openEditor()
        raiseTheRealKeyboard()
        assertEditorFitsAboveKeyboard()
        compose.onNodeWithTag(groupKeyTag("fn")).performScrollTo().performClick()
        compose.waitForIdle()
        val panel = compose.onNodeWithTag(groupPanelTag("fn"), useUnmergedTree = true).fetchSemanticsNode()
        val dock = compose.bounds(DOCK_TAG)
        assertTrue("the Fn panel is above the key bar", panel.positionInWindow.y + panel.size.height <= dock.top + 1)
        assertTrue("the Fn panel stays on screen", panel.positionInWindow.y >= 0)
        assertTrue("the Fn panel leaves the keyboard open",
            ViewCompat.getRootWindowInsets(content)!!.isVisible(WindowInsetsCompat.Type.ime()))
        assertRowsAreTheRowsOnScreen("Fn panel open")
        shot("editor-11-fn-panel")
        compose.onNodeWithTag(groupKeyTag("fn")).performClick()
        assertRowsAreTheRowsOnScreen("Fn panel closed")
    }

    @Test
    fun aSplitPaneGetsItsOwnRowsWithTheKeyboardUp() {
        openEditor()
        raiseTheRealKeyboard()
        assertEditorFitsAboveKeyboard()
        val previous = session()
        val other = runBlocking {
            Desk(desk.rex.endpoint).use { client ->
                client.connect()
                client.attach(desk.ids[0])
                client.split(desk.ids[0], block)
            }
        }
        settled {
            model.terminalUi.value.pocket.view?.windows?.any { window -> window.blocks.any { it.id == other } } == true
        }
        // The parent extends under the IME; swipe the native view's visible area, not that parent's centre.
        val g = geometry()
        val swipeY = (maxOf(g.viewTop, g.paneTop) + minOf(g.viewBottom, g.dockTop)) / 2f - g.paneTop
        compose.onNodeWithTag(PANE_TAG).performTouchInput {
            swipe(start = Offset(width * 0.9f, swipeY), end = Offset(width * 0.1f, swipeY))
        }
        val first = block
        block = other
        // The new pane's view, with its session drawn: on the way the pane has no session at all,
        // which is not the previous one either.
        settled { session().let { it != null && it !== previous && it.frame() != null } && ptyRows() != null }
        openEditor()
        assertRowsAreTheRowsOnScreen("split pane")
        shot("editor-12-split-pane")
        assertTrue("switching split panes leaves the keyboard open",
            ViewCompat.getRootWindowInsets(content)?.isVisible(WindowInsetsCompat.Type.ime()) == true)
        assertTypingReaches(block, left = first, marker = "zqsplittyped", situation = "the split pane")
    }

    @Test
    fun leavingTheTerminalPutsTheKeyboardAway() {
        raiseTheRealKeyboard()
        // The app's own Back, as the system sends it once the keyboard is down: the keyboard's own
        // Back would close it first and prove nothing.
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settled(15_000) {
            model.terminalUi.value.route == Route.Home &&
                ViewCompat.getRootWindowInsets(content)?.isVisible(WindowInsetsCompat.Type.ime()) == false
        }
        shot("editor-13-left-terminal")
    }

    /**
     * Settings › Screen › Top bar hides in full-screen programs with Key bar with the keyboard (Sol's
     * case, Release B): in nvim with the keyboard down the header is away and the key bar is not
     * drawn, and the menu and the keyboard each still have a button on screen, and both work.
     */
    @Test
    fun aFullScreenProgramWithTheHeaderAwayKeepsTheMenuAndTheKeyboard() {
        compose.runOnUiThread {
            model.setScreenPrefs(ScreenPrefs(topBarHide = TopBarHide.FullScreenPrograms))
            model.setKeyBarMode(KeyBarMode.Keyboard)
        }
        openEditor()
        val back = compose.activity.getString(R.string.action_back)
        val more = compose.activity.getString(R.string.action_more)
        val keyboardKey = compose.activity.getString(R.string.key_keyboard)
        fun count(description: String) = compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().size
        // The header steps aside for the program: its back button goes with it.
        settled { frame().alternateScreen && count(back) == 0 }
        shot("editor-14-header-away")
        try {
            settled(5_000) { count(more) == 1 && count(keyboardKey) == 1 }
        } catch (e: AssertionError) {
            throw AssertionError("header away in a full-screen program, keyboard down: ${count(more)} menu buttons, ${count(keyboardKey)} keyboard buttons", e)
        }
        compose.onNodeWithContentDescription(more).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.menu_show_keyboard)).assertExists()
        // The menu is a window of its own: the back key goes to it, and it closes.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        settled { compose.onAllNodesWithText(compose.activity.getString(R.string.menu_show_keyboard)).fetchSemanticsNodes().isEmpty() }
        assertEquals("closing the menu stays in the terminal", Route.Term, model.terminalUi.value.route)
        settled { count(more) == 1 && count(keyboardKey) == 1 }
        raiseTheRealKeyboard()
    }

    private companion object {
        const val SHOTS = "/data/local/tmp/shots"

        /** nvim's colour scheme: its background on every cell, as `:colorscheme` with termguicolors paints it. */
        val SCHEME = 0xFF24243A.toInt()
        val PAINT = "\u001b[48;2;36;36;58m".toByteArray()
    }
}
