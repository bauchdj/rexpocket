package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.CheckRoute
import me.leaver.rexpocket.core.HostLink
import me.leaver.rexpocket.data.DesignMode
import me.leaver.rexpocket.data.SavedHost
import me.leaver.rexpocket.data.TailscaleSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Base64

/**
 * The host dialog's gaps that were found in use: a name another host has is warned about, a pinned
 * host key can be forgotten, a host from a link says to check it, and a tailnet address saves and
 * goes to join. The dialog's fields never idle on Robolectric, so this runs on the emulator only.
 */
@RunWith(AndroidJUnit4::class)
class HostDialogQolTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val saved = mutableListOf<SavedHost>()
    private val fp = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(ByteArray(32) { 3 })
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val tester = HostTester(scope) { CheckRoute() }

    @Before
    fun onADevice() = assumeFalse("a text field in a dialog never idles on Robolectric", onRobolectricApp)

    @After
    fun stop() = scope.cancel()

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    /** The dialog's fields, in the order it lays them out: the name, then the address. */
    private fun field(index: Int) = compose.onAllNodes(hasSetTextAction())[index]

    private fun type(index: Int, text: String) {
        field(index).performScrollTo().performClick().performTextInput(text)
        compose.waitForIdle()
    }

    private fun save() {
        compose.onNodeWithText(string(R.string.action_save)).performClick()
        compose.waitForIdle()
    }

    private fun dialog(
        initial: SavedHost? = null,
        existingHosts: List<SavedHost> = emptyList(),
        fromLink: HostLink.Read.Ok? = null,
        tailscale: TailscaleSettings = TailscaleSettings(),
        onJoinTailnet: () -> Unit = {},
    ) {
        compose.setContent {
            RexTheme(DesignMode.Light) {
                HostDialog(
                    initial = initial, tailscale = tailscale, existingHosts = existingHosts, tester = tester, fromLink = fromLink,
                    onDismiss = {}, onDelete = null, onSave = { saved += it }, onJoinTailnet = onJoinTailnet,
                )
            }
        }
        compose.waitForIdle()
    }

    /** A tailnet address with no tailnet joined: its line saves the host and goes to join. */
    @Test
    fun aTailnetAddressOffersSaveAndJoin() {
        var joined = 0
        dialog(fromLink = HostLink.Read.Ok("mac.tail1234.ts.net:7297", null), onJoinTailnet = { joined++ })
        compose.onNodeWithText(string(R.string.tailscale_need_join_host)).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, joined)
        assertEquals("mac.tail1234.ts.net", saved.single().host)
    }

    @Test
    fun aNameAnotherHostHasIsWarnedAboutButNotRefused() {
        val other = SavedHost(id = "o", label = "Desk", host = "other.local", port = 7297, plaintext = true)
        dialog(existingHosts = listOf(other))
        type(1, "desk.local:7297")
        type(0, "desk")
        compose.onNodeWithText(string(R.string.host_name_taken, "desk")).assertExists()
        save()
        assertEquals("desk", saved.single().label)
    }

    @Test
    fun aPinnedHostKeyCanBeForgottenAndSaveWritesNone() {
        val host = SavedHost(id = "x", label = "vm", host = "vm.example.com", port = 22, plaintext = true, sshUser = "me", sshPassword = "pw", sshHostKey = fp)
        dialog(initial = host)
        compose.onNodeWithText(string(R.string.ssh_host_key_forget)).performScrollTo().performClick()
        compose.waitForIdle()
        // Nothing is forgotten before the confirm.
        assertTrue(compose.onAllNodesWithText(string(R.string.ssh_host_key_trusted, fp)).fetchSemanticsNodes().isNotEmpty())
        // The confirm is the button of the dialog that has the question as its title.
        compose.onNode(
            hasText(string(R.string.ssh_host_key_forget)) and hasClickAction() and
                hasAnyAncestor(hasAnyDescendant(hasText(string(R.string.ssh_host_key_forget_title)))),
        ).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.ssh_host_key_forgotten)).assertExists()
        save()
        assertEquals("", saved.single().sshHostKey)
        assertEquals("pw", saved.single().sshPassword)
    }

    @Test
    fun aHostFromALinkSaysToCheckItAndSavesOnlyOnSave() {
        dialog(fromLink = HostLink.Read.Ok("desk.local:7297", "build vm"))
        compose.onNodeWithText(string(R.string.host_link_check)).assertExists()
        assertTrue(saved.isEmpty())
        save()
        assertEquals("build vm", saved.single().label)
        assertEquals("desk.local", saved.single().host)
    }
}
