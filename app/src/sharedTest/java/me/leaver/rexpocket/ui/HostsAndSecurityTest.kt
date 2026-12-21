package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.AlertPrefs
import me.leaver.rexpocket.core.HostLink
import me.leaver.rexpocket.core.SecurityPrefs
import me.leaver.rexpocket.data.DesignMode
import me.leaver.rexpocket.data.HostStore
import me.leaver.rexpocket.data.SavedHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Hosts and settings on the app's own view model and store: Notifications resets to how the app
 * comes, Export hosts says what it left out and why, a rexpocket://add link asks for Add host
 * without saving anything, and the app lock stands in for the app until the phone confirms the
 * person. Runs on the JVM (Robolectric) and on the emulator.
 */
@RunWith(AndroidJUnit4::class)
class HostsAndSecurityTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val desk = RexOnDesk(listOf("build"))
    private var model: RexViewModel? = null
    private lateinit var store: HostStore

    private val agents = SavedHost(
        id = "agents-id", label = "agents", host = "agents.example.com", port = 22, plaintext = true, sshUser = "me", sshPassword = "pw",
    )

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun seen(text: String, substring: Boolean = false): Boolean =
        compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    private fun app(): RexViewModel {
        val app = freshApp()
        store = desk.saveFor(app)
        store.upsert(agents)
        val m = launchedModel(compose, app)
        model = m
        compose.setContent { RexPocketApp(m) }
        compose.waitForIdle()
        return m
    }

    /** Taps the settings row [label], scrolled into view first: the pages are longer than the screen. */
    private fun tapSettings(label: String) {
        compose.row(label).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @After
    fun stop() {
        model?.let { m -> compose.disconnectAll(m) }
        desk.close()
    }

    @Test
    fun exportHostsSaysItHoldsSshHostsAndNamesWhoItLeftOut() {
        val m = app()
        compose.runOnUiThread {
            m.saveHost(agents.copy(id = "twin-id", host = "twin.example.com"))
            m.hostImport.open()
        }
        compose.waitForIdle()
        assertTrue(seen(string(R.string.export_ssh_only)))
        compose.runOnUiThread { m.hostImport.export { } }
        compose.awaitThat { seen(string(R.string.export_written, 1)) }
        // desk is on a Rex port; the second agents has the first one's name.
        assertTrue(seen(string(R.string.export_left_not_ssh, "desk")))
        assertTrue(seen(string(R.string.export_left_same_name, "agents")))
    }

    /** The view model's side; the dialog it opens has text fields, so it is shown on a device elsewhere. */
    @Test
    fun aHostLinkAsksTheHomeToAddTheHostAndSavesNothing() {
        val app = freshApp()
        store = desk.saveFor(app)
        store.upsert(agents)
        val m = launchedModel(compose, app)
        model = m
        compose.runOnUiThread { m.openHostLink(HostLink.write("ssh://me@vm.example.com:2222", "build vm")) }
        assertEquals(HostLink.Read.Ok("ssh://me@vm.example.com:2222", "build vm"), m.hostLink.value)
        assertEquals(Route.Home, m.terminalUi.value.route)
        assertEquals(listOf("desk", "agents"), store.list().map { it.label })
        compose.runOnUiThread { m.hostLinkShown() }
        // A link with a password in it opens nothing.
        compose.runOnUiThread { m.openHostLink("rexpocket://add?addr=ssh%3A%2F%2Fme%3Apw%40vm.example.com") }
        compose.waitForIdle()
        assertNull(m.hostLink.value)
        assertEquals(listOf("desk", "agents"), store.list().map { it.label })
    }

    @Test
    fun notificationsResetToHowTheAppComesAfterAConfirm() {
        val m = app()
        // The progress bars' switch is this page's, so a reset turns it off too, as the old release's did.
        compose.runOnUiThread { m.setAlertPrefs(AlertPrefs(waiting = false, bells = true, progress = true)) }
        compose.openSettings()
        tapSettings(string(R.string.notifications_title))
        tapSettings(string(R.string.notifications_reset))
        // Nothing changes before the confirm.
        assertFalse(m.alertPrefs.value.waiting)
        compose.onNodeWithText(string(R.string.notifications_reset_confirm)).performClick()
        compose.waitForIdle()
        assertEquals(AlertPrefs(), m.alertPrefs.value)
    }

    @Test
    fun theLockStandsInForTheAppUntilThePhoneSaysYes() {
        var locked by mutableStateOf(true)
        var asks = 0
        var answer = false
        val fake = Authenticate { onResult ->
            asks++
            onResult(if (answer) AuthResult.Confirmed else AuthResult.Cancelled)
        }
        compose.setContent {
            RexTheme(DesignMode.Light) {
                LockGate(locked = locked, authenticate = fake, onAsking = {}, onResult = { result -> if (result == AuthResult.Confirmed) locked = false }) {
                    androidx.compose.material3.Text("the app")
                }
            }
        }
        compose.waitForIdle()
        // The prompt opened by itself, once; a no leaves the lock up and the app out.
        assertEquals(1, asks)
        assertTrue(seen(string(R.string.security_locked_title)))
        assertFalse(seen("the app"))
        answer = true
        compose.onNodeWithContentDescription(string(R.string.security_unlock_description)).performClick()
        compose.waitForIdle()
        assertEquals(2, asks)
        assertTrue(seen("the app"))
        assertFalse(seen(string(R.string.security_locked_title)))
    }

    @Test
    fun securityBlocksScreenshotsAndNeverTurnsTheLockOnWhereThePhoneCannotConfirm() {
        assumeFalse("the phone has a screen lock: Lock RexPocket would open its real prompt", AppLockGate.deviceSecure(compose.activity))
        val m = app()
        compose.openSettings()
        tapSettings(string(R.string.security_title))
        tapSettings(string(R.string.security_block_screenshots))
        assertTrue(m.security.value.blockScreenshots)
        assertTrue(store.security().blockScreenshots)
        tapSettings(string(R.string.security_lock))
        assertFalse("not confirmed, not on", m.security.value.lock)
        assertEquals(SecurityPrefs(blockScreenshots = true), store.security())
        assertTrue(seen(string(R.string.security_lock_no_screen_lock)))
    }
}
