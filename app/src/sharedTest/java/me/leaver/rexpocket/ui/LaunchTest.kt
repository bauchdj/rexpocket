package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.TailnetBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The app started with a saved host, on a Rex that has two sessions: the home, then a pane. */
@RunWith(AndroidJUnit4::class)
class LaunchTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aSavedHostConnectsOnStartAndItsSessionsAreOnTheHome() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.awaitLive(model, desk.host.id, desk.ids.last())

            for (text in listOf("desk", "build", "deploy")) compose.onAllNodesWithText(text).onFirst().assertIsDisplayed()
            assertEquals(Phase.Live, model.hostStates.value.getValue(desk.host.id).phase)
            assertEquals(Route.Home, model.terminalUi.value.route)
        }
    }

    @Test
    fun aTabOnTheHomeOpensItsPaneAndThePhoneTakesIt() {
        // The terminal pane is drawn by libghostty.
        assumeTrue("libghostty is not built for this computer", ghosttyLoads())
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.awaitLive(model, desk.host.id, desk.ids.last())

            // The home names a tab by its place in its session: the first one listed is some session's first.
            compose.onAllNodesWithText(compose.activity.getString(R.string.tab_number, 1)).onFirst().performClick()
            compose.awaitThat { model.terminalUi.value.route == Route.Term }

            compose.awaitThat { model.terminalUi.value.pocket.owning }
            val session = model.terminalUi.value.pocket.activeSessionId
            assertTrue(session in desk.ids)
            val pane = desk.paneOf(session!!, 0)
            assertEquals(model.terminalUi.value.pocket.clientId, desk.rex.ownerOf(pane))
        }
    }

    /**
     * Settings, page by page: a row that opens a page or a dialog ends in a chevron, a row that acts
     * in place does not. The rows are the ones the fork's single Settings list had, on the category
     * page that holds each here.
     */
    @Test
    fun settingsRowsThatOpenAPageEndInAChevron() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.awaitLive(model, desk.host.id, desk.ids.last())
            compose.openSettings()

            fun string(id: Int) = compose.activity.getString(id)
            fun opens(label: String) = assertTrue("$label opens a page", compose.rowHasChevron(label))
            fun acts(id: Int) = assertFalse("${string(id)} acts in place", compose.rowHasChevron(string(id)))
            fun page(id: Int, block: () -> Unit) {
                compose.row(string(id)).performScrollTo().performClick()
                compose.waitForIdle()
                block()
                compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
                compose.waitForIdle()
            }

            opens(string(R.string.settings_developer))
            // A fresh store's tailnet is the built-in Tailscale one, and its row is named after it.
            page(R.string.settings_group_general) { opens(TailnetBackend.Tailscale.displayName) }
            page(R.string.settings_group_terminal) { opens(string(R.string.terminal_font_title)) }
            page(R.string.settings_keyboard) {
                opens(string(R.string.controls_title))
                opens(string(R.string.arrange_title))
            }
            page(R.string.notifications_title) { acts(R.string.alerts_title) }
            page(R.string.settings_group_about) {
                acts(R.string.update_channel)
                acts(R.string.update_title)
                acts(R.string.settings_source)
            }
        }
    }
}
