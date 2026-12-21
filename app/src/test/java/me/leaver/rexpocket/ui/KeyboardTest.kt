package me.leaver.rexpocket.ui

import me.leaver.rexpocket.core.KeyBarMode
import me.leaver.rexpocket.core.TopBarHide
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

    /** Whether the bar is drawn in [mode], with a keyboard on the desk or not, the screen keyboard up or not. */
    private fun drawn(mode: KeyBarMode, deskHides: Boolean = true, desk: Boolean = false, ime: Boolean = false, compose: Boolean = false) =
        mode.shown(mode.docked(hardwareKeyboard = desk, deskHides = deskHides), imeUp = ime, composeOpen = compose)

    @Test
    fun `the key bar is always there by default, the screen keyboard up or down`() {
        assertTrue(drawn(KeyBarMode.Always, ime = false))
        assertTrue(drawn(KeyBarMode.Always, ime = true))
        assertTrue(drawn(KeyBarMode.Always, compose = true))
    }

    @Test
    fun `only with the screen keyboard, the key bar comes with the keyboard or compose`() {
        assertFalse(drawn(KeyBarMode.Keyboard))
        assertTrue(drawn(KeyBarMode.Keyboard, ime = true))
        assertTrue(drawn(KeyBarMode.Keyboard, compose = true))
    }

    @Test
    fun `never shown, the key bar stays away whatever is up`() {
        for (desk in listOf(false, true)) for (deskHides in listOf(false, true)) {
            assertFalse(KeyBarMode.Never.docked(hardwareKeyboard = desk, deskHides = deskHides))
            assertFalse(drawn(KeyBarMode.Never, deskHides = deskHides, desk = desk, ime = true, compose = true))
        }
    }

    @Test
    fun `a desk keyboard hides the key bar unless the person keeps it`() {
        for (mode in listOf(KeyBarMode.Always, KeyBarMode.Keyboard)) {
            assertFalse(mode.docked(hardwareKeyboard = true, deskHides = true))
            assertFalse(drawn(mode, deskHides = true, desk = true, ime = true, compose = true))
            assertTrue(mode.docked(hardwareKeyboard = true, deskHides = false))
            // Without a desk keyboard the switch changes nothing.
            assertEquals(drawn(mode, deskHides = false, ime = true), drawn(mode, deskHides = true, ime = true))
        }
        assertTrue(drawn(KeyBarMode.Always, deskHides = false, desk = true))
        assertFalse(drawn(KeyBarMode.Keyboard, deskHides = false, desk = true))
        assertTrue(drawn(KeyBarMode.Keyboard, deskHides = false, desk = true, compose = true))
    }

    @Test
    fun `the key bar settings come from the switch before them when none is stored`() {
        // Never set, as on an install upgraded from either line: always there, and a desk keyboard
        // hides it, as the old line's default did.
        assertEquals(KeyBarMode.Always, KeyBarMode.fromStored(null))
        assertTrue(KeyBarMode.deskHidesFromStored(deskHides = null, always = null))
        // On kept the bar with a desk keyboard; off on the old line only let one hide it.
        assertFalse(KeyBarMode.deskHidesFromStored(deskHides = null, always = true))
        assertTrue(KeyBarMode.deskHidesFromStored(deskHides = null, always = false))
        // What is stored wins over the switch; a mode this build does not know reads as always.
        assertTrue(KeyBarMode.deskHidesFromStored(deskHides = true, always = true))
        assertFalse(KeyBarMode.deskHidesFromStored(deskHides = false, always = false))
        assertEquals(KeyBarMode.Always, KeyBarMode.fromStored("sometimes"))
        for (mode in KeyBarMode.entries) assertEquals(mode, KeyBarMode.fromStored(mode.pref))
    }

    @Test
    fun `only a key bar that comes and goes with the keyboard holds the grid while it is drawn`() {
        for (mode in KeyBarMode.entries) {
            assertEquals(mode == KeyBarMode.Keyboard, mode.temporary(shown = true))
            assertFalse(mode.temporary(shown = false))
            assertEquals(
                mode == KeyBarMode.Keyboard,
                shouldFreezeTerminalGrid(
                    imeVisible = false,
                    imeBottomPx = 0,
                    composeOpen = false,
                    keyBarAnimating = false,
                    keyBarTemporary = mode.temporary(shown = true),
                ),
            )
        }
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

    /** Settings › Screen › Fit full-screen programs above the keyboard, off: the program's pane slides like a shell's. */
    @Test
    fun `with fitting off a full-screen program follows the pane's switch too`() {
        assertFalse(terminalResizesForKeyboard(resizeOnKeyboard = false, alternateScreen = true, fullScreenResize = false))
        assertTrue(terminalResizesForKeyboard(resizeOnKeyboard = true, alternateScreen = true, fullScreenResize = false))
    }

    private fun hides(mode: TopBarHide, ime: Boolean, alternate: Boolean, resize: Boolean = alternate, dock: Boolean = true, height: Int = 800) =
        shouldHideTerminalChrome(
            resizeOnKeyboard = resize,
            imeVisible = ime,
            imeBottomPx = if (ime) 1000 else 0,
            dock = dock,
            windowHeightDp = height,
            mode = mode,
            alternateScreen = alternate,
        )

    /** Settings › Screen › Top bar hides: each choice, at a shell and in nvim, keyboard up and down. */
    @Test
    fun `the top bar hides as the person chose`() {
        for (alternate in listOf(false, true)) for (ime in listOf(false, true)) {
            val at = "alternate=$alternate ime=$ime"
            assertFalse("never: $at", hides(TopBarHide.Never, ime, alternate))
            assertEquals("with the keyboard: $at", ime, hides(TopBarHide.Keyboard, ime, alternate))
            assertEquals("in full-screen programs: $at", alternate, hides(TopBarHide.FullScreenPrograms, ime, alternate))
            assertEquals("with the keyboard in full-screen programs: $at", ime && alternate, hides(TopBarHide.KeyboardInFullScreenPrograms, ime, alternate))
        }
        // The default is upstream's, which a pane set to resize with the keyboard shares.
        assertTrue(hides(TopBarHide.KeyboardInFullScreenPrograms, ime = true, alternate = false, resize = true))
        assertEquals(TopBarHide.KeyboardInFullScreenPrograms, TopBarHide.fromStored(null))
        // Never means never, even in a short window; the others give a short window its rows.
        assertFalse(hides(TopBarHide.Never, ime = true, alternate = false, height = 400))
        for (mode in TopBarHide.entries - TopBarHide.Never) assertTrue("$mode in a short window", hides(mode, ime = true, alternate = false, height = 400))
        // A desk keyboard took the key bar away: the top bar is the way around, so it stays.
        for (mode in TopBarHide.entries) assertFalse("$mode with a desk keyboard", hides(mode, ime = true, alternate = true, dock = false))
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
