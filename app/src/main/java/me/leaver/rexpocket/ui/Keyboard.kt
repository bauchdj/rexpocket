package me.leaver.rexpocket.ui

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import me.leaver.rexpocket.core.KeyBarMode
import me.leaver.rexpocket.core.TopBarHide

// The two keyboards a terminal has to live with: the screen's, which comes and goes over the pane,
// and a real one on the desk, which needs the screen's bar out of the way.

/**
 * True while a keyboard that is not the screen's is attached: a tablet's cover, a keyboard over
 * Bluetooth or USB, a window on a desk. The activity handles `keyboard` and `keyboardHidden`
 * itself, so the configuration changes when one is connected or taken away rather than the app
 * being restarted around it.
 */
@Composable
internal fun rememberHardwareKeyboard(): Boolean {
    val configuration = LocalConfiguration.current
    return configuration.keyboard == Configuration.KEYBOARD_QWERTY &&
        configuration.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
}

/**
 * Whether the pane's grid follows the screen keyboard's height instead of staying at the full one:
 * the pane's own switch ([resizeOnKeyboard]), or a program on the alternate screen
 * ([alternateScreen]) - nvim, htop, less - which fills every row of its grid and keeps no history,
 * so the rows a held grid would hide behind the keyboard, or off the top, cannot be scrolled back to.
 * [fullScreenResize] (on unless the person turns it off, Settings › Terminal › Screen) lets such a
 * program's pane slide like a shell's instead.
 */
internal fun terminalResizesForKeyboard(resizeOnKeyboard: Boolean, alternateScreen: Boolean, fullScreenResize: Boolean = true): Boolean =
    resizeOnKeyboard || alternateScreen && fullScreenResize

/**
 * Whether transient bottom chrome (the software keyboard, its animation insets, Compose Input, or
 * the key bar expanding/collapsing) is active and must hold the PTY grid steady. When
 * [resizeOnKeyboard] is enabled for the pane, a settled docked keyboard resizes the grid instead of
 * freezing it, while animation frames and Compose Input still hold the grid steady.
 */
internal fun shouldFreezeTerminalGrid(
    imeVisible: Boolean,
    imeBottomPx: Int,
    composeOpen: Boolean,
    keyBarAnimating: Boolean,
    keyBarTemporary: Boolean,
    resizeOnKeyboard: Boolean = false,
): Boolean {
    if (composeOpen || keyBarAnimating) return true
    if (resizeOnKeyboard) return imeVisible != (imeBottomPx > 0)
    return imeVisible || imeBottomPx > 0 || keyBarTemporary
}

/**
 * Whether the layout being measured holds the grid on its own, from the keyboard inset that layout
 * reads ([imeBottomPx], read when the view is measured). Layout sees a new inset a frame before
 * composition does, so [shouldFreezeTerminalGrid] reaches the view only after a layout already
 * shrank it for the keyboard. A grid that does not resize with the keyboard is held from that first
 * layout; a resizing one ([resizeOnKeyboard]) is left to [shouldFreezeTerminalGrid].
 */
internal fun layoutHoldsTerminalGrid(resizeOnKeyboard: Boolean, imeBottomPx: Int): Boolean =
    !resizeOnKeyboard && imeBottomPx > 0

/**
 * Whether the session header and pane bar step aside. They do in [fullScreen], whatever the
 * keyboard does; otherwise as the person chose ([mode], Settings › Terminal › Screen). By default
 * (upstream's) a pane that resizes with the keyboard ([resizeOnKeyboard]: its own switch, or a
 * full-screen program) gives those rows to the program while a docked software keyboard is up.
 * A window below 480dp needs them even while its shell grid stays held, unless the person chose
 * [TopBarHide.Never]. Its compact header stays hidden until the closing inset clears, so it cannot
 * cover the cursor. [dock] keeps navigation reachable when a hardware keyboard takes the key bar
 * away, so a full-screen program ([alternateScreen]) does not hide the bar then either.
 */
internal fun shouldHideTerminalChrome(
    resizeOnKeyboard: Boolean,
    imeVisible: Boolean,
    imeBottomPx: Int,
    dock: Boolean,
    windowHeightDp: Int,
    fullScreen: Boolean = false,
    mode: TopBarHide = TopBarHide.KeyboardInFullScreenPrograms,
    alternateScreen: Boolean = false,
): Boolean {
    if (fullScreen) return true
    val docked = dock && imeBottomPx > 0
    return mode.hides(
        keyboardUp = docked && imeVisible,
        resizing = resizeOnKeyboard,
        alternateScreen = dock && alternateScreen,
        shortWindow = docked && windowHeightDp < 480,
    )
}

/**
 * What the terminal screen draws around its pane to reach the menu and the screen keyboard. The
 * person's choices ([keyBarMode], [keyBarDeskHides], [keyBarInFullScreen], [topBarHide], the pane's
 * [resizeOnKeyboard]) meet the moment ([fullScreen], a desk keyboard, the screen keyboard, a
 * full-screen program, a short window, compose, a closed pane) here, in one place, so that the
 * screen never draws a combination with no way to the menu or to the keyboard.
 */
internal data class TermControls(
    /** The key bar has its place under the pane, drawn now or not. */
    val dock: Boolean,
    /** The key bar is drawn. The keyboard key is always on one of its pills. */
    val keyBar: Boolean,
    /** The session header, with the menu's button, and the pane row under the pane. */
    val topBar: Boolean,
    /** The menu's own button over the pane's corner, standing in for the header's. */
    val menuButton: Boolean,
    /** The keyboard button over the key bar's place: the floating row's, or the pane row's. */
    val keyboardButton: Boolean,
    /** The corner button that leaves full screen, which brings the header back. */
    val exitFullScreen: Boolean,
)

/** The terminal screen's [TermControls] for the person's choices and the moment. */
internal fun termControls(
    fullScreen: Boolean,
    keyBarMode: KeyBarMode,
    hardwareKeyboard: Boolean,
    keyBarDeskHides: Boolean,
    keyBarInFullScreen: Boolean,
    topBarHide: TopBarHide,
    imeUp: Boolean,
    imeBottomPx: Int,
    resizeOnKeyboard: Boolean,
    alternateScreen: Boolean,
    windowHeightDp: Int,
    composeOpen: Boolean,
    paneClosed: Boolean,
): TermControls {
    val dock = TermChrome(fullScreen).keyBar(keyBarMode.docked(hardwareKeyboard, keyBarDeskHides), keyBarInFullScreen) && !paneClosed
    val keyBar = keyBarMode.shown(dock, imeUp, composeOpen)
    val hidden = shouldHideTerminalChrome(
        resizeOnKeyboard = resizeOnKeyboard || alternateScreen,
        imeVisible = imeUp,
        imeBottomPx = imeBottomPx,
        dock = dock,
        windowHeightDp = windowHeightDp,
        fullScreen = fullScreen,
        mode = topBarHide,
        alternateScreen = alternateScreen,
    )
    return TermControls(
        dock = dock,
        keyBar = keyBar,
        topBar = !hidden,
        // The header can stay away with the keyboard down (Top bar hides in full-screen programs, in
        // nvim): the menu then has a button of its own. Not while a docked keyboard is up or going
        // down: the header comes back with it, and the key bar's keyboard key is there meanwhile.
        menuButton = hidden && !fullScreen && imeBottomPx == 0,
        // Whenever the bar has its place but is not drawn (Key bar with the keyboard, keyboard down),
        // whether the header is there or not: it is the one key that brings the keyboard back.
        keyboardButton = dock && !keyBar,
        exitFullScreen = fullScreen,
    )
}

/**
 * How far the pane slides up while the keyboard covers it. The terminal is not resized for the
 * keyboard - the program would take that as a window change and redraw everything - so the pane is
 * moved instead: only as far as needed to keep the lowest row with content above the keyboard,
 * capped at what the keyboard covers.
 *
 * Content is the lowest of the cursor row, visible Kitty images, and the last row with visible
 * cells. A fresh shell near the top of the pane stays put instead of sliding off the top of the
 * screen, while a full-screen program (`pi`, `htop`, Claude Code) that hides the terminal's cursor
 * and draws down to the bottom still shifts by the full keyboard height.
 *
 * The keyboard is measured from the window's bottom edge, and the pane's own bottom edge is
 * [bottomInsetPx] above it: only the part of the keyboard above that line covers the pane, and
 * moving the pane by more than that covers would hide rows off the top of the screen for nothing.
 *
 * What the pane has to clear is the lowest thing floating over it, which is the dock and not the
 * keyboard's top edge: the dock rises with the keyboard and sits on the last [bottomInsetPx] of the
 * window, so on the terminal screen the inset is the navigation bar alone and the dock's own height
 * is not part of it.
 */
internal fun imeShift(
    imePx: Int,
    paneHeightPx: Int,
    contentBottomRow: Int? = null,
    cellHeightPx: Float = 0f,
    bottomInsetPx: Int = 0,
): Float {
    if (imePx <= 0 || paneHeightPx <= 0) return 0f
    val coveredPx = (imePx - bottomInsetPx).coerceIn(0, paneHeightPx)
    if (coveredPx <= 0) return 0f
    val maxShift = coveredPx.toFloat()
    if (contentBottomRow == null || cellHeightPx <= 0f) return maxShift
    if (contentBottomRow < 0) return 0f
    val contentBottomPx = (contentBottomRow + 1) * cellHeightPx
    val visibleHeightPx = paneHeightPx - coveredPx
    return (contentBottomPx - visibleHeightPx).coerceIn(0f, maxShift)
}
