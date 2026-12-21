package me.leaver.rexpocket.core

/**
 * The terminal screen's choices on Settings › Terminal › Screen, each with the phone-first default:
 * when the top bar steps aside ([topBarHide]), whether a full-screen program gets each key as typed
 * even with autocorrect on ([keyByKey]), whether its pane resizes above the screen keyboard
 * ([resize], else it slides), the colour of the pane's edges ([paneEdge]), whether full screen keeps
 * the key bar ([keyBarInFullScreen]), and which way the app turns ([rotation]).
 */
data class ScreenPrefs(
    val topBarHide: TopBarHide = TopBarHide.KeyboardInFullScreenPrograms,
    val keyByKey: Boolean = true,
    val resize: Boolean = true,
    val paneEdge: PaneEdge = PaneEdge.Program,
    val keyBarInFullScreen: Boolean = false,
    val rotation: Rotation = Rotation.Phone,
)

/**
 * When the terminal's top bar (the session header and the pane row) steps aside for the pane, on
 * Settings › Terminal › Screen. Full screen hides it whatever the choice. [KeyboardInFullScreenPrograms]
 * is upstream 0.3.10's behaviour and the default: the screen keyboard up over nvim, htop or less, or
 * over a pane set to resize with the keyboard, gives those rows to the program.
 */
enum class TopBarHide(val pref: String) {
    /** The top bar stays, keyboard or not. */
    Never("never"),

    /** The top bar steps aside while the screen keyboard is up, whatever runs. */
    Keyboard("keyboard"),

    /** The top bar steps aside while a full-screen program (the alternate screen) runs, keyboard or not. */
    FullScreenPrograms("fullscreen_programs"),

    /** The top bar steps aside while the screen keyboard is up over a full-screen program, or a pane that resizes with it. */
    KeyboardInFullScreenPrograms("keyboard_fullscreen_programs");

    /**
     * Whether the top bar steps aside. [keyboardUp]: the docked screen keyboard covers the window and
     * is up; [resizing]: the pane on screen resizes with the keyboard (a full-screen program, or the
     * pane's own switch); [alternateScreen]: a full-screen program runs; [shortWindow]: a window
     * under 480 dp with the keyboard up, which needs the rows whatever the choice, unless [Never].
     */
    fun hides(keyboardUp: Boolean, resizing: Boolean, alternateScreen: Boolean, shortWindow: Boolean): Boolean = when (this) {
        Never -> false
        Keyboard -> keyboardUp || shortWindow
        FullScreenPrograms -> alternateScreen || shortWindow
        KeyboardInFullScreenPrograms -> keyboardUp && resizing || shortWindow
    }

    companion object {
        fun fromPref(value: String?): TopBarHide? = entries.firstOrNull { it.pref == value }

        /** The choice as stored, or the default: upstream's, which the person asked to keep. */
        fun fromStored(value: String?): TopBarHide = fromPref(value) ?: KeyboardInFullScreenPrograms
    }
}

/**
 * The colour of the strip a pane's grid leaves at its edges (the part of a row below the last whole
 * row, and of a column past the last whole column, and the pane's margins), on Settings › Terminal ›
 * Screen. [Program] (the default) extends the colour the program paints its last row, so nvim's
 * colour scheme reaches the edges; [Terminal] keeps the terminal's own background there.
 */
enum class PaneEdge(val pref: String) {
    Program("program"), Terminal("terminal");

    companion object {
        fun fromPref(value: String?): PaneEdge? = entries.firstOrNull { it.pref == value }
        fun fromStored(value: String?): PaneEdge = fromPref(value) ?: Program
    }
}

/**
 * Which way the app turns, on Settings › Screen. [Phone] (the default) follows the phone, its
 * rotation lock included; [Portrait] and [Landscape] hold the app upright or on its side, either way
 * up, whatever the phone's own setting.
 */
enum class Rotation(val pref: String) {
    Phone("phone"), Portrait("portrait"), Landscape("landscape");

    companion object {
        fun fromPref(value: String?): Rotation? = entries.firstOrNull { it.pref == value }
        fun fromStored(value: String?): Rotation = fromPref(value) ?: Phone
    }
}
