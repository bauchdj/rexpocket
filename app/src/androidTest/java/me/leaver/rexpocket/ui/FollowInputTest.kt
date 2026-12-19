package me.leaver.rexpocket.ui

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.flowOf
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.BlockInfo
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.SessionView
import me.leaver.rexpocket.core.TerminalFeed
import me.leaver.rexpocket.core.WindowInfo
import me.leaver.rexpocket.data.DesignMode
import me.leaver.rexpocket.terminal.TerminalSession
import me.leaver.rexpocket.terminal.TerminalView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A key on the bar and Paste go to the program through Rex, not through the pane's terminal, so
 * the pane is told to follow them to the newest output the way typing does: someone who had
 * scrolled back sees what the key did. A real libghostty-vt pane, so on the emulator only.
 */
@RunWith(AndroidJUnit4::class)
class FollowInputTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var acts = 0

    private fun string(id: Int) = compose.activity.getString(id)

    @Before
    fun show() {
        val view = SessionView(revision = 2, sessionId = SESSION, label = "work", activeWindowId = TAB.id, windows = listOf(TAB))
        val history = (1..300).joinToString("") { "line $it\r\n" }.toByteArray()
        compose.setContent {
            RexTheme(DesignMode.Light) {
                TermScreen(
                    state = PocketState(phase = Phase.Live, activeSessionId = SESSION, view = view),
                    fontScale = 1f,
                    textSizes = remember { TabTextSizeState() },
                    terminalTypeface = Typeface.MONOSPACE,
                    onBack = {},
                    onOpenSession = {},
                    watchPane = { flowOf(TerminalFeed.Snapshot(snapshot(), start = true, end = true), TerminalFeed.Output(history)) },
                    onRetry = {},
                    onDismissNotice = {},
                    onAct = { acts++ },
                    upload = null,
                    onAttach = {},
                    onCancelUpload = {},
                    onDismissUpload = {},
                    onRetryUpload = {},
                    resizeTerminalOnKeyboard = false,
                    onResizeTerminalOnKeyboard = {},
                    keyBarWithKeyboard = true,
                )
            }
        }
        compose.waitUntil(10_000) { pane() != null }
        compose.waitUntil(10_000) { requireNotNull(pane()).frame()?.atBottom == true }
    }

    /** A snapshot a real Rex sent. */
    private fun snapshot(): ByteArray = requireNotNull(javaClass.getResourceAsStream("/rex-snapshot.bin")).use { it.readBytes() }

    private fun pane(): TerminalSession? {
        var found: TerminalSession? = null
        compose.runOnUiThread { found = find(compose.activity.window.decorView)?.session }
        return found
    }

    private fun find(view: View): TerminalView? = when (view) {
        is TerminalView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
        else -> null
    }

    private fun scrollBack(): TerminalSession {
        val session = requireNotNull(pane())
        compose.runOnUiThread { session.scroll(-20) }
        assertFalse("the pane was scrolled back", requireNotNull(session.frame()).atBottom)
        return session
    }

    @Test
    fun aKeyOnTheBarBringsThePaneToTheNewestOutput() {
        val session = scrollBack()
        // The pane's own resizes go through the session too: count from here.
        val before = acts
        compose.onNode(hasContentDescription(string(R.string.key_tab)) and hasClickAction()).performClick()
        compose.waitForIdle()
        assertTrue("the key went to Rex", acts > before)
        assertTrue("the pane follows the key to the bottom", requireNotNull(session.frame()).atBottom)
    }

    @Test
    fun pasteBringsThePaneToTheNewestOutput() {
        compose.runOnUiThread { clipboardSet(compose.activity, "echo hi") }
        val session = scrollBack()
        val before = acts
        // The bar's Paste, which may be scrolled out of its pill.
        // Paste reads the clipboard, while the system's copied overlay may still hold the focus:
        // see readingClipboardInBackground.
        readingClipboardInBackground(compose.activity) {
            compose.onNodeWithContentDescription(string(R.string.key_paste)).performScrollTo().performClick()
            compose.waitForIdle()
        }
        assertTrue("the paste went to Rex", acts > before)
        assertTrue("the pane follows the paste to the bottom", requireNotNull(session.frame()).atBottom)
    }

    private companion object {
        const val SESSION = "session:test"
        val TAB = WindowInfo(
            id = "window:main",
            label = "main",
            focusedBlockId = "block:main",
            zoomedBlockId = null,
            blocks = listOf(BlockInfo("block:main", "main", null, null, null)),
        )
    }
}

private const val FOLLOW_INPUT_CLIPBOARD_PERMISSION = "android.permission.READ_CLIPBOARD_IN_BACKGROUND"

/**
 * Runs [block] holding READ_CLIPBOARD_IN_BACKGROUND, adopted from the shell, so that the clipboard
 * reads in it do not depend on the window focus. From Android 13 a copy brings up the system's
 * copied overlay, which takes the focus, and only the app in focus may read the clipboard; the
 * read is still the real one, only the focus rule is lifted.
 */
private fun <T> readingClipboardInBackground(context: Context, block: () -> T): T {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return block()
    val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
    ui.adoptShellPermissionIdentity(FOLLOW_INPUT_CLIPBOARD_PERMISSION)
    try {
        check(context.checkSelfPermission(FOLLOW_INPUT_CLIPBOARD_PERMISSION) == PackageManager.PERMISSION_GRANTED) {
            "the shell did not lend $FOLLOW_INPUT_CLIPBOARD_PERMISSION"
        }
        return block()
    } finally {
        ui.dropShellPermissionIdentity()
    }
}
