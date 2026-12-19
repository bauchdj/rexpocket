package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.core.Phase
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The app started with a saved host, on a Rex that has two sessions: the home, then a pane. */
@RunWith(AndroidJUnit4::class)
class LaunchTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `a saved host connects on start and its sessions are on the home`() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = launchedModel(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.awaitLive(model, desk.host.id, desk.ids.last())

            for (text in listOf("desk", "build", "deploy")) compose.onAllNodesWithText(text).onFirst().assertIsDisplayed()
            assertEquals(Phase.Live, model.hostStates.value.getValue(desk.host.id).phase)
            assertEquals(Route.Home, model.terminalUi.value.route)
        }
    }

    @Test
    fun `a tab on the home opens its pane, and the phone takes it`() {
        // The terminal pane is drawn by libghostty.
        assumeTrue("libghostty is not built for this computer", ghosttyLoads())
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = launchedModel(compose, app)
            compose.setContent { RexPocketApp(model) }
            val session = desk.ids.first()
            compose.awaitLive(model, desk.host.id, session)

            val tab = desk.tabs(session).first()
            compose.onNodeWithText(tab).performClick()
            compose.awaitThat { model.terminalUi.value.route == Route.Term }

            val pane = desk.paneOf(session, 0)
            compose.awaitThat { model.terminalUi.value.pocket.owning }
            assertEquals(session, model.terminalUi.value.pocket.activeSessionId)
            assertEquals(model.terminalUi.value.pocket.clientId, desk.rex.ownerOf(pane))
        }
    }
}
