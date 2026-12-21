package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.data.HostStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings › General › Reopen the last tab on launch: on (the default) a launch goes back to the
 * terminal the person left; off it opens the home, unless Android closed the app on the terminal.
 */
@RunWith(AndroidJUnit4::class)
class ReopenLastTabTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun launched(reopen: Boolean?, recreated: Boolean, check: (RexOnDesk, RexViewModel) -> Unit) {
        RexOnDesk().use { desk ->
            val app = freshApp()
            val store: HostStore = desk.saveFor(app, lastSession = desk.ids.last())
            reopen?.let(store::setReopenLastTab)
            val model = desk.launch(compose, app, recreated)
            compose.awaitLive(model, desk.host.id, desk.ids.last())
            check(desk, model)
        }
    }

    @Test
    fun byDefaultALaunchGoesBackToTheTerminal() = launched(reopen = null, recreated = false) { desk, model ->
        compose.awaitThat { model.terminalUi.value.route == Route.Term }
        assertEquals(desk.ids.last(), model.terminalUi.value.pocket.activeSessionId)
    }

    @Test
    fun offALaunchStaysOnTheHome() = launched(reopen = false, recreated = false) { _, model ->
        Thread.sleep(500)
        compose.waitForIdle()
        assertEquals(Route.Home, model.terminalUi.value.route)
    }

    @Test
    fun offTheTerminalStillComesBackAfterAndroidClosedTheApp() = launched(reopen = false, recreated = true) { desk, model ->
        compose.awaitThat { model.terminalUi.value.route == Route.Term }
        assertEquals(desk.ids.last(), model.terminalUi.value.pocket.activeSessionId)
    }
}
