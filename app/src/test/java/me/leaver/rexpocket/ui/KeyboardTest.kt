package me.leaver.rexpocket.ui

import me.leaver.rexpocket.terminal.viewportHiddenTopPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two keyboards a terminal lives with. The pane is moved for the screen keyboard and never
 * resized for it - a program takes a resize as a window change and redraws everything - and a
 * keyboard on the desk sends its keys to the pane without the screen's bar in the way.
 */
class KeyboardTest {
    @Test
    fun `a closed keyboard moves nothing`() {
        assertEquals(0f, imeShift(imePx = 0, paneHeightPx = 1000), 0.01f)
    }

    @Test
    fun `the pane moves by the keyboard, so the bottom of the terminal stays above it`() {
        // What has to stay on screen is the last row of the grid, where a program draws the line
        // being typed into - not the cursor, which a full-screen program hides.
        assertEquals(400f, imeShift(imePx = 400, paneHeightPx = 1000), 0.01f)
    }

    @Test
    fun `a keyboard taller than the pane takes the whole pane`() {
        assertEquals(1000f, imeShift(imePx = 1400, paneHeightPx = 1000), 0.01f)
    }

    @Test
    fun `a pane that has not been laid out yet is left alone`() {
        assertEquals(0f, imeShift(imePx = 400, paneHeightPx = 0), 0.01f)
    }

    @Test
    fun `a prompt near the top does not slide off screen`() {
        // 50 rows at 20px = 1000px pane; keyboard covers the bottom 400px (rows 30..49).
        // Content ending at row 2 (60px) is already well above the keyboard.
        assertEquals(
            0f,
            imeShift(imePx = 400, paneHeightPx = 1000, contentBottomRow = 2, cellHeightPx = 20f),
            0.01f,
        )
    }

    @Test
    fun `content reaching the bottom shifts by the full keyboard height`() {
        // Row 49 ends at 1000px, so keeping it above the 400px keyboard takes the full 400px shift.
        assertEquals(
            400f,
            imeShift(imePx = 400, paneHeightPx = 1000, contentBottomRow = 49, cellHeightPx = 20f),
            0.01f,
        )
    }

    @Test
    fun `content partly covered by the keyboard shifts only as far as needed`() {
        // Row 34 ends at 700px; visible height above keyboard is 600px, so only a 100px shift is needed.
        assertEquals(
            100f,
            imeShift(imePx = 400, paneHeightPx = 1000, contentBottomRow = 34, cellHeightPx = 20f),
            0.01f,
        )
    }

    @Test
    fun `an empty viewport with no cursor does not shift`() {
        assertEquals(
            0f,
            imeShift(imePx = 400, paneHeightPx = 1000, contentBottomRow = -1, cellHeightPx = 20f),
            0.01f,
        )
    }

    @Test
    fun `the room under the pane is not part of what the keyboard covers`() {
        // The pane stops 250px above the window's bottom edge, so of a 400px keyboard only 150px
        // reach it: content ending at row 34 (700px) already fits in the 850px still visible.
        assertEquals(
            0f,
            imeShift(imePx = 400, paneHeightPx = 1000, contentBottomRow = 34, cellHeightPx = 20f, bottomInsetPx = 250),
            0.01f,
        )
    }

    @Test
    fun `content to the last row shifts by what the keyboard covers, not by its height`() {
        // A phone pane shaped like the one measured on a 1440x3200 device: 40 rows of 60px (a
        // 2400px grid) in a 2430px pane, a 1111px keyboard over the 75px navigation bar. The
        // keyboard covers 1036px of the pane, so 1394px stay visible and the last row needs a
        // shift of 1006px - not 1111px, which would leave rows behind the top bar for nothing.
        assertEquals(
            1006f,
            imeShift(imePx = 1111, paneHeightPx = 2430, contentBottomRow = 39, cellHeightPx = 60f, bottomInsetPx = 75),
            0.01f,
        )
    }

    @Test
    fun `content a few rows up shifts only by what is still covered`() {
        // The same pane with content to row 35: 2160px of content in the 1394px left visible.
        assertEquals(
            766f,
            imeShift(imePx = 1111, paneHeightPx = 2430, contentBottomRow = 35, cellHeightPx = 60f, bottomInsetPx = 75),
            0.01f,
        )
    }

    @Test
    fun `a keyboard that never reaches the pane moves nothing`() {
        // The pane ends above the keyboard's top edge: there is nothing to move out of its way.
        assertEquals(
            0f,
            imeShift(imePx = 400, paneHeightPx = 1000, contentBottomRow = 49, cellHeightPx = 20f, bottomInsetPx = 400),
            0.01f,
        )
    }

    @Test
    fun `the key bar goes with a keyboard on the desk, unless it was asked for`() {
        assertFalse(keyBarShown(hardwareKeyboard = true, always = false))
        assertTrue(keyBarShown(hardwareKeyboard = true, always = true))
        assertTrue(keyBarShown(hardwareKeyboard = false, always = false))
        assertTrue(keyBarShown(hardwareKeyboard = false, always = true))
    }

    @Test
    fun `terminal grid stays frozen across keyboard and key bar transitions`() {
        // Resting state with keyboard down and key bar idle: grid may fit.
        assertFalse(
            shouldFreezeTerminalGrid(
                imeVisible = false,
                imeBottomPx = 0,
                composeOpen = false,
                keyBarAnimating = false,
                keyBarTemporary = false,
            ),
        )

        // IME hiding: isImeVisible flipped false while imeBottomPx is still animating down.
        assertTrue(
            shouldFreezeTerminalGrid(
                imeVisible = false,
                imeBottomPx = 120,
                composeOpen = false,
                keyBarAnimating = false,
                keyBarTemporary = false,
            ),
        )

        // Key bar exit animation still shrinking after IME insets reached 0.
        assertTrue(
            shouldFreezeTerminalGrid(
                imeVisible = false,
                imeBottomPx = 0,
                composeOpen = false,
                keyBarAnimating = true,
                keyBarTemporary = false,
            ),
        )

        // Compose Input bar open without IME visible.
        assertTrue(
            shouldFreezeTerminalGrid(
                imeVisible = false,
                imeBottomPx = 0,
                composeOpen = true,
                keyBarAnimating = false,
                keyBarTemporary = true,
            ),
        )
    }

    @Test
    fun `resize mode allows settled keyboard height while freezing transitions and compose`() {
        // Settled with software keyboard up: grid resizes to the viewport above the keyboard.
        assertFalse(
            shouldFreezeTerminalGrid(
                imeVisible = true,
                imeBottomPx = 1000,
                composeOpen = false,
                keyBarAnimating = false,
                keyBarTemporary = true,
                resizeOnKeyboard = true,
            ),
        )

        // Resting with keyboard down: grid grows back to full height.
        assertFalse(
            shouldFreezeTerminalGrid(
                imeVisible = false,
                imeBottomPx = 0,
                composeOpen = false,
                keyBarAnimating = false,
                keyBarTemporary = false,
                resizeOnKeyboard = true,
            ),
        )

        // IME opening before insets arrive (or floating keyboard with 0 bottom inset): hold grid.
        assertTrue(
            shouldFreezeTerminalGrid(
                imeVisible = true,
                imeBottomPx = 0,
                composeOpen = false,
                keyBarAnimating = false,
                keyBarTemporary = true,
                resizeOnKeyboard = true,
            ),
        )

        // IME hiding while bottom inset is still animating down: hold grid until settled.
        assertTrue(
            shouldFreezeTerminalGrid(
                imeVisible = false,
                imeBottomPx = 120,
                composeOpen = false,
                keyBarAnimating = false,
                keyBarTemporary = false,
                resizeOnKeyboard = true,
            ),
        )

        // Key bar animating in or out: hold grid until idle.
        assertTrue(
            shouldFreezeTerminalGrid(
                imeVisible = true,
                imeBottomPx = 1000,
                composeOpen = false,
                keyBarAnimating = true,
                keyBarTemporary = true,
                resizeOnKeyboard = true,
            ),
        )

        // Compose Input open: hold grid so multiline draft growth does not trigger PTY resizes.
        assertTrue(
            shouldFreezeTerminalGrid(
                imeVisible = true,
                imeBottomPx = 1000,
                composeOpen = true,
                keyBarAnimating = false,
                keyBarTemporary = true,
                resizeOnKeyboard = true,
            ),
        )
    }

    @Test
    fun `a tall window hides chrome only for a docked resizing keyboard`() {
        assertTrue(
            shouldHideTerminalChrome(
                resizeOnKeyboard = true,
                imeVisible = true,
                imeBottomPx = 1000,
                dock = true,
                windowHeightDp = 800,
            ),
        )
        assertFalse(
            shouldHideTerminalChrome(
                resizeOnKeyboard = false,
                imeVisible = true,
                imeBottomPx = 1000,
                dock = true,
                windowHeightDp = 800,
            ),
        )
        // IME closing: restore top/pane bars immediately so they do not pop in after the inset settles.
        assertFalse(
            shouldHideTerminalChrome(
                resizeOnKeyboard = true,
                imeVisible = false,
                imeBottomPx = 200,
                dock = true,
                windowHeightDp = 800,
            ),
        )
        // Zero bottom inset (pre-animation or floating keyboard): do not hide bars.
        assertFalse(
            shouldHideTerminalChrome(
                resizeOnKeyboard = true,
                imeVisible = true,
                imeBottomPx = 0,
                dock = true,
                windowHeightDp = 800,
            ),
        )
        // Hardware keyboard without key bar: keep top/pane bars visible so controls remain reachable.
        assertFalse(
            shouldHideTerminalChrome(
                resizeOnKeyboard = true,
                imeVisible = true,
                imeBottomPx = 1000,
                dock = false,
                windowHeightDp = 800,
            ),
        )
    }

    @Test
    fun `a short held viewport keeps its header clear until the IME inset is gone`() {
        for (height in intArrayOf(320, 479, 480, 800)) {
            assertEquals(
                height < 480,
                shouldHideTerminalChrome(
                    resizeOnKeyboard = false,
                    imeVisible = true,
                    imeBottomPx = 1000,
                    dock = true,
                    windowHeightDp = height,
                ),
            )
            assertEquals(
                height < 480,
                shouldHideTerminalChrome(
                    resizeOnKeyboard = false,
                    imeVisible = false,
                    imeBottomPx = 200,
                    dock = true,
                    windowHeightDp = height,
                ),
            )
        }
    }

    @Test
    fun `full screen hides the terminal chrome whatever the keyboard does`() {
        for (resize in listOf(false, true)) for (ime in listOf(false, true)) for (dock in listOf(false, true)) {
            assertTrue(
                shouldHideTerminalChrome(
                    resizeOnKeyboard = resize,
                    imeVisible = ime,
                    imeBottomPx = if (ime) 1000 else 0,
                    dock = dock,
                    windowHeightDp = 800,
                    fullScreen = true,
                ),
            )
        }
    }

    @Test
    fun `a program on the alternate screen resizes with the keyboard, a shell follows the pane's switch`() {
        assertTrue(terminalResizesForKeyboard(resizeOnKeyboard = false, alternateScreen = true))
        assertTrue(terminalResizesForKeyboard(resizeOnKeyboard = true, alternateScreen = true))
        assertTrue(terminalResizesForKeyboard(resizeOnKeyboard = true, alternateScreen = false))
        assertFalse(terminalResizesForKeyboard(resizeOnKeyboard = false, alternateScreen = false))
    }

    @Test
    fun `a held grid is held by the first layout that has the keyboard, before composition freezes it`() {
        // Composition still has no keyboard (it reads the inset a frame after layout): not frozen yet.
        assertFalse(
            shouldFreezeTerminalGrid(
                imeVisible = false,
                imeBottomPx = 0,
                composeOpen = false,
                keyBarAnimating = false,
                keyBarTemporary = false,
            ),
        )
        // The layout that already has the keyboard's inset holds the shell's grid by itself.
        assertTrue(layoutHoldsTerminalGrid(resizeOnKeyboard = false, imeBottomPx = 1))
        assertTrue(layoutHoldsTerminalGrid(resizeOnKeyboard = false, imeBottomPx = 1000))
        // Without a keyboard, or for a grid that resizes with it, the layout holds nothing.
        assertFalse(layoutHoldsTerminalGrid(resizeOnKeyboard = false, imeBottomPx = 0))
        assertFalse(layoutHoldsTerminalGrid(resizeOnKeyboard = true, imeBottomPx = 1000))
        assertFalse(layoutHoldsTerminalGrid(resizeOnKeyboard = true, imeBottomPx = 0))
    }

    @Test
    fun `with the keyboard up nvim gets the rows on screen and its first line is not hidden`() {
        // A 2400 px pane of 60 px rows, nvim drawing all 40 of them with its cursor on the first
        // line, and a keyboard covering the bottom 1000 px.
        val cell = 60f
        val paneHeight = 2400
        val ime = 1000
        val viewport = paneHeight - ime

        fun gridRows(alternateScreen: Boolean): Int {
            val frozen = shouldFreezeTerminalGrid(
                imeVisible = true,
                imeBottomPx = ime,
                composeOpen = false,
                keyBarAnimating = false,
                keyBarTemporary = false,
                resizeOnKeyboard = terminalResizesForKeyboard(resizeOnKeyboard = false, alternateScreen = alternateScreen),
            )
            // A frozen grid keeps the rows of the pane at its full height; a free one is fitted to the view.
            return if (frozen) (paneHeight / cell).toInt() else (viewport / cell).toInt()
        }

        // On the alternate screen the rows sent to the pty are the rows on screen, so nothing is hidden.
        val rows = gridRows(alternateScreen = true)
        assertEquals(23, rows)
        assertTrue(rows * cell <= viewport)
        assertEquals(
            0f,
            viewportHiddenTopPx(frameRows = rows, contentBottomRow = rows - 1, cellHeightPx = cell, viewportHeightPx = viewport),
            0.01f,
        )

        // A held shell keeps all its rows, but its cursor wins over older output below it.
        val held = gridRows(alternateScreen = false)
        assertEquals(40, held)
        assertEquals(
            0f,
            viewportHiddenTopPx(frameRows = held, contentBottomRow = held - 1, cellHeightPx = cell, viewportHeightPx = viewport, cursorRow = 0),
            0.01f,
        )
    }

    @Test
    fun `a held viewport keeps every cursor row visible above older output`() {
        for (cursor in 0 until 40) {
            val hidden = viewportHiddenTopPx(40, 39, 60f, 1400, cursorRow = cursor)
            val top = cursor * 60f - hidden
            assertTrue("cursor $cursor is above the viewport", top >= 0f)
            assertTrue("cursor $cursor is below the viewport", top + 60f <= 1400)
        }
        assertEquals(0f, viewportHiddenTopPx(40, 0, 60f, 1400, cursorRow = 0), 0.01f)
    }

    @Test
    fun `a hidden cursor does not change content following`() {
        assertEquals(1000f, viewportHiddenTopPx(40, 39, 60f, 1400, cursorRow = -1), 0.01f)
        assertEquals(1000f, viewportHiddenTopPx(40, 39, 60f, 1400, cursorRow = 40), 0.01f)
        assertEquals(0f, viewportHiddenTopPx(40, -1, 60f, 1400), 0.01f)
    }

    @Test
    fun `an unmeasured viewport cannot pan`() {
        assertEquals(0f, viewportHiddenTopPx(0, 0, 60f, 1400), 0.01f)
        assertEquals(0f, viewportHiddenTopPx(40, 39, 0f, 1400), 0.01f)
        assertEquals(0f, viewportHiddenTopPx(40, 39, 60f, 0), 0.01f)
    }
}
