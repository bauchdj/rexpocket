package me.leaver.rexpocket.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.FileUpload
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Sharing into the app: the share waits on its sheet, which names the pane it would go to - the last
 * one the phone showed - until Paste or Send is tapped; then the text is pasted (with no Enter) or
 * the files uploaded through the pill, and the pane is shown. The whole app on its real view model,
 * started by the share and connecting to ScriptedRex while the sheet is up. On the JVM and on a
 * device.
 */
@RunWith(AndroidJUnit4::class)
class ShareTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // The pane a share ends on is drawn by libghostty.
    @Before
    fun needsGhostty() = assumeTrue("libghostty is not built for this computer", ghosttyLoads())

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun sheetRow(text: String) = compose.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(hasTestTag(ACTION_SHEET_TAG)))

    /**
     * The app as a share starts it: nothing running yet, [request] handed in before the screen is
     * up, the last host saved and, with [remembered], the pane the phone showed last. The home is
     * where the person left it, so the terminal does not resume under the sheet.
     */
    private fun startWith(desk: RexOnDesk, request: ShareRequest, remembered: Pair<String, String>?): RexViewModel {
        val app = freshApp()
        val store = desk.saveFor(app)
        if (remembered != null) {
            store.setLastSession(desk.host.id, remembered.first)
            store.setLastPane(desk.host.id, remembered.first, remembered.second, desk.ids)
        }
        val m = desk.launch(compose, app)
        compose.runOnUiThread { m.offerShare(request) }
        compose.setContent { RexPocketApp(m) }
        compose.awaitLive(m, desk.host.id, desk.ids.last())
        return m
    }

    @Test
    fun sharedTextIsPastedIntoTheLastPaneOnlyAfterTheTap() {
        RexOnDesk().use { desk ->
            val session = desk.ids[1]
            val pane = desk.paneOf(session, 1)
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "make deploy")
            val request = readShare(compose.activity, intent)!!
            assertEquals("make deploy", request.text)
            val m = startWith(desk, request, session to pane)

            // The sheet names the host and session the pane is in, and nothing went to it on its own.
            compose.onNode(hasText(string(R.string.share_to, "desk · deploy"), substring = true)).assertExists()
            compose.assertStaysHome(m, 500)
            assertTrue("pasted before the tap: ${desk.rex.pastes}", desk.rex.pastes.isEmpty())

            sheetRow(string(R.string.share_paste)).assertIsEnabled().performClick()
            compose.awaitThat { desk.rex.pastes.isNotEmpty() && m.terminalUi.value.route == Route.Term }
            assertEquals(listOf(pane to "make deploy"), desk.rex.pastes.toList())
            assertEquals(pane, m.terminalUi.value.pocket.view?.focusedBlock()?.id)
            assertTrue("typed into the pane as well", desk.rex.calls.none { it == "com.superlogical.terminal.write $pane" })
        }
    }

    @Test
    fun withNoRememberedPaneThePickerChoosesWhereFilesGo() {
        RexOnDesk(listOf("build")).use { desk ->
            val file = File(compose.activity.cacheDir, "notes.txt").apply { writeText("from the phone\n") }
            val m = startWith(desk, ShareRequest(null, listOf(SharedFile(Uri.fromFile(file), "notes.txt", file.length()))), remembered = null)
            compose.onNodeWithText(string(R.string.share_pick)).assertExists()
            val pane = desk.paneOf(desk.ids[0], 0)
            // The only session's first tab.
            compose.onNode(hasText(string(R.string.tab_number, 1)) and hasClickAction() and hasAnyAncestor(hasTestTag(ACTION_SHEET_TAG)))
                .performClick()
            compose.waitForIdle()
            assertTrue(desk.rex.uploads.isEmpty())
            sheetRow(string(R.string.share_send)).assertIsEnabled().performClick()
            compose.awaitThat { desk.rex.uploads.isNotEmpty() }
            val sent = desk.rex.uploads.single()
            assertEquals(pane, sent.block)
            assertEquals("notes.txt", sent.name)
            assertArrayEquals(file.readBytes(), sent.bytes)
            compose.awaitThat { m.terminalUi.value.route == Route.Term }
        }
    }

    @Test
    fun aFileOverRexsLimitCannotBeSent() {
        RexOnDesk().use { desk ->
            val session = desk.ids[1]
            val big = SharedFile(Uri.parse("content://elsewhere/big.iso"), "big.iso", FileUpload.MAX_BYTES + 1)
            val m = startWith(desk, ShareRequest(null, listOf(big)), session to desk.paneOf(session, 1))
            compose.onNodeWithText(string(R.string.share_too_large)).assertExists()
            sheetRow(string(R.string.share_send)).assertIsNotEnabled()
            compose.runOnUiThread { m.sendShare() }
            compose.assertStaysHome(m, 300)
            assertTrue(desk.rex.calls.none { it.startsWith(FileUpload.UPLOAD_BEGIN) })
        }
    }
}
