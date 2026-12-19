package me.leaver.rexpocket.ui

import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.emptyFlow
import me.leaver.rexpocket.core.BlockInfo
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.PocketSession
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.SessionView
import me.leaver.rexpocket.core.WindowInfo
import me.leaver.rexpocket.data.DesignMode

// The terminal screen as RexApp shows it: TermScreen on a PocketState a test gives it, since that
// comes from Rex. The screens that need a Rex behind them go through RexOnDesk (see AppHarness).

/** TermScreen with the arguments a screen test does not care about left at what a fresh app has. */
@Composable
internal fun TermOnState(
    state: PocketState,
    onBack: () -> Unit = {},
    onAct: (suspend PocketSession.() -> Unit) -> Unit = {},
) {
    RexTheme(DesignMode.Light) {
        TermScreen(
            state = state,
            fontScale = 1f,
            terminalTypeface = Typeface.MONOSPACE,
            textSizes = remember { TabTextSizeState() },
            onBack = onBack,
            onOpenSession = {},
            watchPane = { emptyFlow() },
            onRetry = {},
            onDismissNotice = {},
            onAct = onAct,
            upload = null,
            onAttach = {},
            onCancelUpload = {},
            onDismissUpload = {},
            onRetryUpload = {},
            resizeTerminalOnKeyboard = false,
            onResizeTerminalOnKeyboard = {},
        )
    }
}

internal const val TEST_SESSION = "session:test"

internal fun testPane(id: String, label: String = id) = BlockInfo("block:$id", label, null, null, null)

internal fun tabOf(vararg panes: BlockInfo, id: String = "window:build", label: String = "build") =
    WindowInfo(id = id, label = label, focusedBlockId = panes.firstOrNull()?.id, zoomedBlockId = null, blocks = panes.toList())

/** A live session showing [tab], held by the phone unless [released]. */
internal fun liveState(tab: WindowInfo = tabOf(testPane("left")), released: Boolean = false, phase: Phase = Phase.Live) = PocketState(
    phase = phase,
    activeSessionId = TEST_SESSION,
    view = SessionView(revision = 2, sessionId = TEST_SESSION, label = "work", activeWindowId = tab.id, windows = listOf(tab)),
    owning = !released,
    released = released,
)
