package me.leaver.rexpocket.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.SeenCheck

/**
 * What the home's session and tab sheets ask of a connected host. None of it attaches the session
 * or takes a pane, so a desktop showing it keeps its sizes: Rex lets a connection rename, move and
 * close tabs, and rename, move and end sessions, it is not attached to.
 */
sealed interface HomeAction {
    data class RenameSession(val sessionId: String, val label: String) : HomeAction
    data class EndSession(val sessionId: String) : HomeAction
    data class RenameTab(val sessionId: String, val windowId: String, val label: String) : HomeAction
    data class CloseTab(val sessionId: String, val windowId: String) : HomeAction

    /** Moves a session to place [to] (0 is first) in Rex's order, the one every client shows. */
    data class MoveSession(val sessionId: String, val to: Int) : HomeAction

    /** Moves a tab to place [to] in its session's tab order, as Rex's tab bar has it. */
    data class MoveTab(val sessionId: String, val windowId: String, val to: Int) : HomeAction
}

/** The line that says [this] failed, with the reason as its one argument. */
@StringRes
internal fun HomeAction.failedText(): Int = when (this) {
    is HomeAction.RenameSession, is HomeAction.RenameTab -> R.string.home_failed_rename
    is HomeAction.EndSession -> R.string.home_failed_end
    is HomeAction.CloseTab -> R.string.home_failed_close
    is HomeAction.MoveSession, is HomeAction.MoveTab -> R.string.home_failed_move
}

/** The panes of each host in [hostIds] with a done, failed or idle report not seen yet, for Mark all as seen. */
internal fun unseenByHost(
    hostIds: Collection<String>,
    states: Map<String, PocketState>,
    seenOn: (hostId: String) -> SeenCheck,
): Map<String, List<String>> = buildMap {
    for (id in hostIds) {
        val state = states[id] ?: continue
        val panes = unseenPanes(state, seenOn(id), state.views.values.flatMap { it.windows })
        if (panes.isNotEmpty()) put(id, panes)
    }
}

/**
 * A name to change: Save sends it when it is new. An empty name, or Automatic name, gives the
 * session or tab back the name Rex chose for it (`set_label` and `set_window_label` with an empty
 * label restore it), so a rename can always be undone.
 */
@Composable
internal fun RenameDialog(title: String, current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember(current) { mutableStateOf(current) }
    fun save() {
        val label = text.trim()
        if (label == current) onDismiss() else onSave(label)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Colors.surface,
        title = { Text(title, color = Colors.ink) },
        text = {
            Column {
                Field(stringResource(R.string.field_name), text, autoFocus = true) { text = it }
                Text(
                    stringResource(R.string.rename_empty_hint),
                    color = Colors.muted,
                    fontSize = TextStyles.label,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { save() }) { Text(stringResource(R.string.action_save), color = Colors.accent) } },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave("") }) { Text(stringResource(R.string.rename_automatic), color = Colors.accent) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = Colors.muted) }
            }
        },
    )
}

/** Asks before something no undo brings back: ending a session, closing a tab. */
@Composable
internal fun HomeConfirmDialog(title: String, body: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Colors.surface,
        title = { Text(title, color = Colors.ink) },
        text = { Text(body, color = Colors.muted) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = Colors.danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = Colors.muted) } },
    )
}
