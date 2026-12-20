package me.leaver.rexpocket.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.leaver.rexpocket.terminal.TerminalSession
import me.leaver.rexpocket.terminal.TerminalTheme
import me.leaver.rexpocket.terminal.TerminalView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.floor

/**
 * How far the screen keyboard moves a real pane, through [imeShift] and the held grid's actual
 * viewport. A real libghostty-vt pane, so on a device only; KeyboardTest has the arithmetic alone.
 *
 * The pane's grid is the phone's either way: when the desk holds the pane's size Rex keeps the
 * program at the desk's size, but the phone's terminal is still the pane's own, so a short screen
 * - the owner's seven prompts with the desk holding it - is the same short screen here.
 */
@RunWith(AndroidJUnit4::class)
class KeyboardShiftTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var session: TerminalSession
    private lateinit var view: TerminalView

    /** What the pane last reported as it drew: the lowest row with content, and a row's height. */
    private var contentBottom: Int? = null
    private var reportedRow: Float? = null
    private var rows = 0
    private var row = 0f

    @Before
    fun open() = onMain {
        view = TerminalView(context)
        view.theme = TerminalTheme(
            foreground = 0xFF101010.toInt(),
            background = 0xFFFAFAF5.toInt(),
            cursor = 0xFF0050FF.toInt(),
            selection = 0xFFFFCC00.toInt(),
        )
        view.onContentBoundsChanged = { bottomRow, cellHeightPx ->
            contentBottom = bottomRow
            reportedRow = cellHeightPx
        }
        view.measure(exactly(WIDTH), exactly(HEIGHT))
        view.layout(0, 0, WIDTH, HEIGHT)
        session = requireNotNull(TerminalSession.create(80, 24)) { "libghostty-vt could not make a terminal" }
        // The view fits the grid to itself as the session is set.
        view.session = session
        row = view.rowHeight
        rows = requireNotNull(session.frame()).rows
    }

    @After
    fun close() = onMain {
        view.session = null
        session.close()
    }

    /** What the keyboard covers: some 40 % of the pane, as on a phone held upright. */
    private val ime get() = (HEIGHT * 0.4).toInt()

    /** The shift for what [text] leaves on the screen, with [bottomInsetPx] of the keyboard below the pane's own bottom edge. */
    private fun shiftAfter(text: String, bottomInsetPx: Int = 0): Float {
        session.feedOutput(text.toByteArray())
        onMain {
            val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            bitmap.recycle()
        }
        assertNotNull("the pane reported what it drew", contentBottom)
        assertEquals("the height of a row the pane reported", row, requireNotNull(reportedRow), 0.01f)
        return imeShift(ime, HEIGHT, contentBottom, reportedRow ?: 0f, bottomInsetPx)
    }

    private fun prompts(n: Int) = (1..n).joinToString("\r\n") { "user@desk %" } + " "

    /** How far the bottom of the grid is under the part of the keyboard that covers the pane. */
    private fun gridBelowKeyboard(coveredPx: Int) = rows * row - (HEIGHT - coveredPx)

    @Test
    fun aFewPromptsStayWhereTheyAre() {
        // The owner's screen: seven prompts, the cursor on the last, all above the keyboard.
        val shift = shiftAfter(prompts(7))
        assertEquals("the cursor's row is the lowest with content", 6, contentBottom)
        assertTrue("the prompts end well above the keyboard", 7 * row < HEIGHT - ime)
        assertEquals("nothing to move for", 0f, shift, 0.01f)
    }

    @Test
    fun aCursorJustUnderTheKeyboardMovesThePaneOnlyAsFarAsItsRow() {
        // The cursor on the row the keyboard's edge cuts: the pane moves by what of it is covered, not to the cursor.
        val cursorRow = ((HEIGHT - ime) / row).toInt()
        val shift = shiftAfter(prompts(cursorRow + 1))
        assertEquals(cursorRow, contentBottom)
        assertEquals((cursorRow + 1) * row - (HEIGHT - ime), shift, 2f)
        assertTrue("well short of the cursor's row", shift < cursorRow * row)
        assertTrue("the first prompt is still in view", shift <= row + 1f)
    }

    @Test
    fun longOutputMovesThePaneByWhatTheKeyboardCoversLessTheGridsSparePixels() {
        // The cursor on the last row after a long listing: the bottom of the grid stays in view, so
        // the pane moves up by all of the keyboard but the pixels under the grid's last row.
        val shift = shiftAfter((1..rows * 3).joinToString("\r\n") { "line $it" })
        assertEquals("the cursor is on the last row", rows - 1, contentBottom)
        assertEquals(gridBelowKeyboard(ime), shift, 1f)
        assertTrue("within a row of the whole keyboard", ime - shift < row + 1f)
    }

    @Test
    fun drawingUnderTheCursorKeepsTheBottomOfTheGridInView() {
        // A status line on the last row with the cursor higher up, as an editor draws: what is
        // drawn counts as content as the cursor does, so the pane moves as it does for long output.
        val shift = shiftAfter(prompts(3) + "\u001b7\u001b[$rows;1Hstatus\u001b8")
        assertEquals("the status line is the lowest row with content", rows - 1, contentBottom)
        assertEquals(gridBelowKeyboard(ime), shift, 1f)
    }

    @Test
    fun aFullScreenProgramWithItsCursorHiddenMovesThePaneAsFar() {
        // The alternate screen with a status line at the bottom and no cursor in view, as a
        // full-screen program leaves it.
        val shift = shiftAfter("\u001b[?1049h\u001b[?25l\u001b[$rows;1Hstatus")
        assertEquals(rows - 1, contentBottom)
        assertEquals(gridBelowKeyboard(ime), shift, 1f)
    }

    @Test
    fun aFullScreenProgramDrawingOnlyNearTheTopIsNotMoved() {
        // The alternate screen is the program's own; what it drew is above the keyboard.
        val shift = shiftAfter("\u001b[?1049h\u001b[H" + prompts(3))
        assertEquals("the cursor's row is the lowest with content", 2, contentBottom)
        assertEquals(0f, shift, 0.01f)
    }

    @Test
    fun anEmptyScreenWithNoCursorHasNothingToLift() {
        val shift = shiftAfter("\u001b[?1049h\u001b[?25l")
        assertEquals(-1, contentBottom)
        assertEquals(0f, shift, 0.01f)
    }

    @Test
    fun theNavigationBarUnderTheDockIsNotCoveredTwice() {
        // The dock sits on the last 144 px of the window, so that much of the keyboard never
        // reaches the pane.
        val nav = 144
        val shift = shiftAfter((1..rows * 3).joinToString("\r\n") { "line $it" }, bottomInsetPx = nav)
        assertEquals(gridBelowKeyboard(ime - nav), shift, 1f)
        assertTrue("less than the whole keyboard", shift <= ime - nav)
    }

    @Test
    fun aHeldViewportKeepsEveryCursorRowVisibleAboveOlderOutput() = onMain {
        session.feedOutput(prompts(rows).toByteArray())
        view.setGridFrozen(true)
        view.measure(exactly(WIDTH), exactly(HEIGHT - ime))
        view.layout(0, 0, WIDTH, HEIGHT - ime)

        for (cursorRow in 0 until rows) {
            session.feedOutput("\u001b[${cursorRow + 1};1H\u001b[2K% ".toByteArray())
            val frame = requireNotNull(session.frame())
            assertEquals("the shell's grid is held", rows, frame.rows)
            assertEquals(cursorRow, frame.cursorY)
            val cursorTop = frame.cursorY * row - view.hiddenTopPx(frame)
            assertTrue("cursor row $cursorRow is above the viewport: $cursorTop", cursorTop >= 0f)
            assertTrue("cursor row $cursorRow is below the viewport", cursorTop + row <= view.height)
        }

        session.feedOutput("\u001b[2J\u001b[H% ".toByteArray())
        val cleared = requireNotNull(session.frame())
        assertEquals(rows, cleared.rows)
        assertEquals(0, cleared.cursorY)
        assertEquals("clear leaves the prompt at the visible top", 0f, view.hiddenTopPx(cleared), 0.01f)
    }

    /**
     * The keyboard's inset reaches layout a frame before the screen's composition, so the layout
     * that shrinks the pane for the keyboard runs while the grid is not yet frozen. Its resize waits
     * a moment to settle; on a slow frame that wait ended before the next composition froze the
     * grid, and a held shell went from 50 rows to the 28 above the keyboard (device-test 50617382532).
     */
    @Test
    fun aLayoutWithTheKeyboardHoldsTheGridBeforeTheScreenFreezesIt() {
        onMain {
            view.holdsGrid = { true }
            view.measure(exactly(WIDTH), exactly(HEIGHT - ime))
            view.layout(0, 0, WIDTH, HEIGHT - ime)
        }
        // Far longer than the resize's settling wait, with no composition coming to freeze it.
        Thread.sleep(SETTLED_MS)
        onMain { assertEquals("the held grid is not resized by the layout", rows, requireNotNull(session.frame()).rows) }

        // The keyboard goes: the layout no longer holds the grid, and the whole pane is its again.
        onMain {
            view.holdsGrid = { false }
            view.measure(exactly(WIDTH), exactly(HEIGHT))
            view.layout(0, 0, WIDTH, HEIGHT)
        }
        Thread.sleep(SETTLED_MS)
        onMain { assertEquals("the grid is the whole pane", rows, requireNotNull(session.frame()).rows) }
    }

    /** The same layout when nothing holds the grid is resized once it settles: the race the hold closes. */
    @Test
    fun aLayoutThatHoldsNothingResizesTheGridOnceItSettles() {
        onMain {
            view.measure(exactly(WIDTH), exactly(HEIGHT - ime))
            view.layout(0, 0, WIDTH, HEIGHT - ime)
        }
        Thread.sleep(SETTLED_MS)
        onMain {
            val frame = requireNotNull(session.frame())
            assertEquals("the grid follows the shorter pane", floor((HEIGHT - ime) / row).toInt(), frame.rows)
            assertTrue("fewer rows than the held grid", frame.rows < rows)
        }
    }

    /**
     * A pane that opens with the keyboard up has no grid to hold: its new terminal takes the rows
     * the layout has, as it would without the keyboard, instead of keeping the 80x24 it was made
     * with while its program is told another size (device-test 50677928189, a tab opened with the
     * keyboard up). The grid it was given is then held like any other.
     */
    @Test
    fun aTerminalOpenedUnderAHoldingLayoutTakesThatLayoutsGrid() {
        val opened = requireNotNull(TerminalSession.create(80, 24)) { "libghostty-vt could not make a terminal" }
        try {
            val shorter = HEIGHT - ime
            var given = 0
            onMain {
                view.session = null
                view.holdsGrid = { true }
                view.setGridFrozen(true)
                view.measure(exactly(WIDTH), exactly(shorter))
                view.layout(0, 0, WIDTH, shorter)
                view.session = opened
                given = requireNotNull(opened.frame()).rows
                assertEquals("the new terminal has the layout's rows", floor(shorter / row).toInt(), given)
            }
            onMain {
                view.measure(exactly(WIDTH), exactly(shorter - 3 * row.toInt()))
                view.layout(0, 0, WIDTH, shorter - 3 * row.toInt())
            }
            Thread.sleep(SETTLED_MS)
            onMain { assertEquals("the grid it was given is held", given, requireNotNull(opened.frame()).rows) }
        } finally {
            onMain { view.session = null }
            opened.close()
        }
    }

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    private fun exactly(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)

    private companion object {
        const val WIDTH = 1000
        const val HEIGHT = 1800

        /** Well past TerminalSession's resize settling wait (80 ms). */
        const val SETTLED_MS = 500L
    }
}
