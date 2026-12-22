package me.leaver.rexpocket.ui

import me.leaver.rexpocket.core.KeyBarMode
import me.leaver.rexpocket.core.TopBarHide
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * The terminal screen never leaves the person without a way to the menu or to the screen keyboard,
 * whatever they chose and whatever the moment: one run for every combination of the choices that
 * decide what the screen draws (Key bar, Hide with a desk keyboard, Key bar in full screen, Top bar
 * hides, the pane's own Resize with the keyboard), each walking every moment (full screen, a desk
 * keyboard, the screen keyboard down, docked, floating or closing, a full-screen program, a short
 * window, compose, a closed pane) through what is on screen ([termControls]) with taps alone: the
 * terminal's gestures may all be off. Sol's case (Release B review) was Top bar hides in full-screen
 * programs with Key bar with the keyboard: in nvim with the keyboard down there was neither.
 */
@RunWith(Parameterized::class)
class TermControlsTest(private val choices: Choices) {
    data class Choices(
        val keyBarMode: KeyBarMode,
        val deskHides: Boolean,
        val keyBarInFullScreen: Boolean,
        val topBarHide: TopBarHide,
        val paneResizes: Boolean,
    ) {
        override fun toString() =
            "keyBar=$keyBarMode deskHides=$deskHides inFullScreen=$keyBarInFullScreen topBarHides=$topBarHide paneResizes=$paneResizes"
    }

    /** The screen keyboard: down, docked over the bottom, floating (no inset), or on its way down. */
    enum class Ime(val up: Boolean, val bottomPx: Int) { Down(false, 0), Docked(true, 900), Floating(true, 0), Closing(false, 300) }

    data class Moment(
        val fullScreen: Boolean,
        val deskKeyboard: Boolean,
        val ime: Ime,
        val alternateScreen: Boolean,
        val shortWindow: Boolean,
        val composeOpen: Boolean,
        val paneClosed: Boolean,
    )

    private fun controls(m: Moment) = termControls(
        fullScreen = m.fullScreen,
        keyBarMode = choices.keyBarMode,
        hardwareKeyboard = m.deskKeyboard,
        keyBarDeskHides = choices.deskHides,
        keyBarInFullScreen = choices.keyBarInFullScreen,
        topBarHide = choices.topBarHide,
        imeUp = m.ime.up,
        imeBottomPx = m.ime.bottomPx,
        resizeOnKeyboard = choices.paneResizes,
        alternateScreen = m.alternateScreen,
        windowHeightDp = if (m.shortWindow) 400 else 800,
        composeOpen = m.composeOpen,
        paneClosed = m.paneClosed,
    )

    private fun menuOnScreen(c: TermControls) = c.topBar || c.menuButton

    /**
     * Where each tap on what [m] shows leads: the keyboard key (on a pill of the key bar, which always
     * has it) or the keyboard button raises or puts away the keyboard; the corner button leaves full
     * screen; the menu's Show keyboard (for a pane that takes input) and Full screen.
     */
    private fun taps(m: Moment): List<Pair<String, Moment>> {
        val c = controls(m)
        val toggled = m.copy(ime = if (m.ime.up) Ime.Down else Ime.Docked)
        return buildList {
            if (c.keyBar) add("the key bar's keyboard key" to toggled)
            if (c.keyboardButton) add("the keyboard button" to toggled)
            if (c.exitFullScreen) add("leave full screen" to m.copy(fullScreen = false))
            if (menuOnScreen(c)) {
                if (!m.paneClosed) add("the menu's Show keyboard" to toggled)
                add("the menu's Full screen" to m.copy(fullScreen = !m.fullScreen))
            }
        }
    }

    /** The taps from [start] to a moment where [reached], or null when no taps get there. */
    private fun path(start: Moment, reached: (Moment) -> Boolean): List<String>? {
        val seen = mutableSetOf(start)
        val queue = ArrayDeque(listOf(start to emptyList<String>()))
        while (queue.isNotEmpty()) {
            val (m, taken) = queue.removeFirst()
            if (reached(m)) return taken
            for ((tap, next) in taps(m)) if (seen.add(next)) queue.addLast(next to taken + tap)
        }
        return null
    }

    private val moments: List<Moment> = buildList {
        val tf = listOf(false, true)
        for (full in tf) for (desk in tf) for (ime in Ime.entries) for (alt in tf) for (short in tf) for (compose in tf) for (closed in tf) {
            add(Moment(full, desk, ime, alt, short, compose, closed))
        }
    }

    @Test
    fun theMenuIsAlwaysReachable() {
        val stuck = moments.filter { m -> path(m) { menuOnScreen(controls(it)) } == null }
        if (stuck.isNotEmpty()) fail("$choices: no way to the menu from ${stuck.size} moments, e.g. ${stuck.first()} drawing ${controls(stuck.first())}")
    }

    @Test
    fun theKeyboardCanAlwaysBeRaised() {
        // A closed pane takes no input: there is nothing to type into, so no keyboard to raise.
        val stuck = moments.filter { !it.paneClosed }.filter { m -> path(m) { it.ime.up } == null }
        if (stuck.isNotEmpty()) fail("$choices: no way to raise the keyboard from ${stuck.size} moments, e.g. ${stuck.first()} drawing ${controls(stuck.first())}")
    }

    /**
     * The case of the review, under every choice: in a full-screen program with the keyboard down the
     * menu is on screen, and so is a keyboard key or button wherever the key bar has its place (with
     * none, the menu's Show keyboard is the way, as it always was).
     */
    @Test
    fun aFullScreenProgramWithTheKeyboardDownKeepsBothOnScreen() {
        val m = Moment(fullScreen = false, deskKeyboard = false, ime = Ime.Down, alternateScreen = true, shortWindow = false, composeOpen = false, paneClosed = false)
        val c = controls(m)
        if (!menuOnScreen(c)) fail("$choices: no menu button on screen: $c")
        if (c.dock && !c.keyBar && !c.keyboardButton) fail("$choices: no keyboard key or button on screen: $c")
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun choices(): List<Array<Any>> {
            val tf = listOf(false, true)
            return buildList {
                for (mode in KeyBarMode.entries) for (desk in tf) for (inFull in tf) for (hide in TopBarHide.entries) for (resize in tf) {
                    add(arrayOf(Choices(mode, desk, inFull, hide, resize)))
                }
            }
        }
    }
}
