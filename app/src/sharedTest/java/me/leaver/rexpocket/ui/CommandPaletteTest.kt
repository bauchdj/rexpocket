package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.ListedSession
import me.leaver.rexpocket.core.PocketSession
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.SessionView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The command palette over the terminal screen: opened from the key bar's first key, typing
 * narrows the rows on screen, the arrows and Return run a row, another session opens that session,
 * a tab of this one is shown without leaving it, and a destructive row asks first. TermScreen on the
 * app's real view model, as TermMenuTest drives it.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CommandPaletteTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // The terminal pane is drawn by libghostty.
    @Before
    fun needsGhostty() = assumeTrue("libghostty is not built for this computer", ghosttyLoads())

    private fun string(id: Int) = compose.activity.getString(id)

    private val acts = mutableListOf<suspend PocketSession.() -> Unit>()
    private val openedSessions = mutableListOf<String>()
    private val openedTabs = mutableListOf<Pair<String, String>>()
    private var wentHome = false

    /** A live session "work" with tabs build and logs, and another session "tau". */
    private fun twoSessions(): PocketState {
        val build = tabOf(testPane("left"), testPane("right"), id = "window:build", label = "build")
        val logs = tabOf(testPane("logs"), id = "window:logs", label = "logs")
        val work = SessionView(2, TEST_SESSION, "work", build.id, listOf(build, logs))
        return liveState(build).copy(
            sessions = listOf(ListedSession(TEST_SESSION, "work"), ListedSession("session:tau", "tau")),
            view = work,
        )
    }

    private fun show(state: PocketState = twoSessions()) {
        val model = termModel()
        compose.setContent {
            TermOnModel(
                model,
                state,
                onAct = { acts += it },
                onBack = { wentHome = true },
                onOpenSession = { openedSessions += it },
                onOpenTab = { session, tab -> openedTabs += session to tab },
            )
        }
        compose.waitForIdle()
    }

    /** The key bar's first key, by its own click action: the bar is scrolled on a narrow screen. */
    private fun open() {
        compose.onNode(hasContentDescription(string(R.string.command_palette)) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    /** The labels of the rows the palette shows, top to bottom. */
    private fun rows(): List<String> = compose.onAllNodes(hasTestTag(PALETTE_ROW_TAG))
        .fetchSemanticsNodes()
        .sortedBy { it.positionInRoot.y }
        .map { node -> node.config[SemanticsProperties.Text].first().text }

    private fun type(text: String) {
        compose.onNode(hasSetTextAction()).performTextInput(text)
        compose.waitForIdle()
    }

    private fun keys(key: Key) {
        compose.onNode(hasSetTextAction()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun paletteOpen() = compose.onAllNodes(hasTestTag(PALETTE_FIELD_TAG)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theKeyBarOpensItWithTheSearchFieldAndRows() {
        show()
        open()
        compose.onNode(hasTestTag(PALETTE_FIELD_TAG)).assertIsDisplayed()
        val all = rows()
        assertTrue("the other session is a row: $all", "tau" in all)
        assertTrue("the other tab is a row: $all", "logs" in all)
        assertTrue("the open tab is not: $all", "build" !in all)
    }

    @Test
    fun typingNarrowsTheRows() {
        show()
        open()
        // Rex calls them Split Pane Right and Split Pane Down; the phone's names are found by either.
        type("split")
        // Labels starting with the word rank first; rows that only hold its letters follow.
        assertEquals(setOf(string(R.string.menu_split_right), string(R.string.menu_split_below)), rows().take(2).toSet())
        type(" bel")
        assertEquals(listOf(string(R.string.menu_split_below)), rows())
    }

    @Test
    fun theArrowsAndReturnRunTheSelectedRow() {
        show()
        open()
        type("split")
        assertTrue("the two split rows come first: ${rows()}", rows().take(2).toSet() == setOf(string(R.string.menu_split_right), string(R.string.menu_split_below)))
        keys(Key.DirectionDown)
        keys(Key.Enter)
        assertTrue("the palette closed", !paletteOpen())
        assertEquals("the second row went to the pane", 1, acts.size)
    }

    @Test
    fun escapeClosesIt() {
        show()
        open()
        type("tab")
        keys(Key.Escape)
        assertTrue(!paletteOpen())
        assertTrue(acts.isEmpty())
    }

    @Test
    fun anotherSessionIsOpenedBySessionId() {
        show()
        open()
        type("tau")
        assertEquals("tau", rows().first())
        keys(Key.Enter)
        assertEquals(listOf("session:tau"), openedSessions)
    }

    @Test
    fun aTabOfThisSessionIsShownWithoutLeavingIt() {
        show()
        open()
        type("logs")
        keys(Key.Enter)
        assertEquals(1, acts.size)
        assertTrue(openedSessions.isEmpty())
    }

    @Test
    fun closingATabAsksFirst() {
        show()
        open()
        type("close tab")
        compose.onNodeWithText(string(R.string.menu_close_tab)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.confirm_close_tab, "build")).assertIsDisplayed()
        assertTrue("nothing closed before the answer", acts.isEmpty())
    }

    @Test
    fun theOldPalettesRowsAreBack() {
        show()
        open()
        val all = rows()
        for (id in listOf(
            R.string.palette_next_pane, R.string.palette_previous_pane, R.string.palette_copy_pane_id,
            R.string.select_text, R.string.palette_clear_terminal, R.string.palette_reset_terminal, R.string.palette_back_home,
        )) {
            assertTrue("${string(id)} is a row: $all", string(id) in all)
        }
        assertTrue("the keyboard is a row: $all", string(R.string.menu_show_keyboard) in all || string(R.string.menu_hide_keyboard) in all)
    }

    @Test
    fun clearingTheTerminalAsksFirst() {
        show()
        open()
        type("clear terminal")
        compose.onNodeWithText(string(R.string.palette_clear_terminal)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.confirm_clear_terminal)).assertIsDisplayed()
        assertTrue("nothing cleared before the answer", acts.isEmpty())
        compose.onNodeWithText(string(R.string.action_clear)).performClick()
        compose.waitForIdle()
        assertEquals("Clear went to the session", 1, acts.size)
    }

    @Test
    fun backToTheHostsLeavesTheTerminal() {
        show()
        open()
        type(string(R.string.palette_back_home))
        keys(Key.Enter)
        assertTrue(wentHome)
    }

    @Test
    fun aTabOfAnotherLoadedSessionOpensThere() {
        val tauTab = tabOf(testPane("deploy"), id = "window:deploy", label = "deploy")
        val tau = SessionView(3, "session:tau", "tau", tauTab.id, listOf(tauTab))
        val state = twoSessions().let { it.copy(views = it.views + (tau.sessionId to tau)) }
        show(state)
        open()
        type("deploy")
        assertEquals("deploy", rows().first())
        keys(Key.Enter)
        assertEquals(listOf("session:tau" to "window:deploy"), openedTabs)
    }
}
