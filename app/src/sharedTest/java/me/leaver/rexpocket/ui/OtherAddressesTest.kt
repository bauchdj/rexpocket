package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.SshKeys
import me.leaver.rexpocket.data.DesignMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generate key and Show public key, driven on their own: a text field in a dialog never idles on
 * Robolectric.
 */
@RunWith(AndroidJUnit4::class)
class OtherAddressesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun seen(text: String, substring: Boolean = false): Boolean =
        compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun generateKeyShowsThePublicHalfInTheImportForm() {
        var key = ""
        compose.setContent {
            RexTheme(DesignMode.Light) {
                var current by remember { mutableStateOf("") }
                Column { SshKeyActions(hostName = "mac", privateKey = current, passphrase = "", onGenerated = { current = it; key = it }) }
            }
        }
        compose.onNodeWithText(string(R.string.ssh_key_generate)).performClick()
        compose.waitForIdle()
        assertTrue(key.contains("OPENSSH PRIVATE KEY"))
        val line = SshKeys.publicKeyOf(key)!!
        assertTrue(seen("# mac\n$line"))
        assertFalse("the private key is never shown", seen("PRIVATE KEY", substring = true))
        compose.onNodeWithText(string(R.string.action_done)).performClick()
        compose.waitForIdle()

        // Generate again: it asks before the key is replaced, and Cancel keeps it.
        compose.onNodeWithText(string(R.string.ssh_key_generate)).performClick()
        compose.waitForIdle()
        assertTrue(seen(string(R.string.ssh_key_replace_title)))
        val first = key
        compose.onNodeWithText(string(R.string.action_cancel)).performClick()
        compose.waitForIdle()
        assertEquals(first, key)
        compose.onNodeWithText(string(R.string.ssh_key_generate)).performClick()
        compose.onNodeWithText(string(R.string.ssh_key_replace)).performClick()
        compose.waitForIdle()
        assertTrue(first != key)

        // Show public key: the same line as the key's, read back.
        compose.onNodeWithText(string(R.string.action_done)).performClick()
        compose.onNodeWithText(string(R.string.ssh_key_show_public)).performClick()
        compose.waitForIdle()
        assertTrue(seen("# mac\n" + SshKeys.publicKeyOf(key)))
    }
}
