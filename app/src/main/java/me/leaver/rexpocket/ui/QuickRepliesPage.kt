package me.leaver.rexpocket.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.QuickReplies

/** The quick reply being added, as [QuickRepliesPage]'s `editing`; the others are their index in the list. */
internal const val NEW_QUICK_REPLY = -1

/**
 * Settings › Terminal › Quick replies: the list in its order, each row opening its editor, with
 * Move up and Move down beside it (and as TalkBack actions); Add at the end, and Restore defaults
 * once one of the app's own has gone. The editor has the text, Save and Delete; [editing] says
 * which one it is open on (null shows the list), kept by the caller so its Back can close it. A
 * delete says so, with Undo, until the list changes again.
 */
@Composable
internal fun SheetScope.QuickRepliesPage(
    replies: QuickReplies,
    onChange: (QuickReplies) -> Unit,
    editing: Int?,
    onEditing: (Int?) -> Unit,
) {
    // The list as it was before the last delete, while Undo can put it back.
    var undo by remember { mutableStateOf<Pair<String, QuickReplies>?>(null) }
    if (editing != null) {
        val adding = editing == NEW_QUICK_REPLY
        var text by rememberSaveable(editing) { mutableStateOf(if (adding) "" else replies.items.getOrNull(editing).orEmpty()) }
        Column(Modifier.imePadding().padding(top = 8.dp)) {
            Field(stringResource(R.string.quick_replies_field), text, autoFocus = true, singleLine = false, minLines = 2) { text = it }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (!adding) {
                    RowButton(stringResource(R.string.action_delete), {
                        replies.items.getOrNull(editing)?.let { undo = it to replies }
                        onChange(replies.delete(editing))
                        onEditing(null)
                    })
                    Spacer(Modifier.width(8.dp))
                }
                PrimaryButton(stringResource(R.string.action_save), modifier = Modifier.weight(1f), enabled = QuickReplies.clean(text) != null) {
                    onChange(if (adding) replies.add(text) else replies.edit(editing, text))
                    undo = null
                    onEditing(null)
                }
            }
        }
        return
    }
    Text(
        stringResource(R.string.quick_replies_body),
        color = Colors.muted,
        fontSize = TextStyles.label,
        lineHeight = labelLeading,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, end = 4.dp),
    )
    undo?.let { (gone, before) ->
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.card))
                .background(Colors.surface).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.quick_reply_deleted, QuickReplies.short(gone, max = 24)),
                color = Colors.ink,
                fontSize = TextStyles.label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            )
            Text(
                stringResource(R.string.action_undo),
                color = Colors.accent,
                fontSize = TextStyles.label,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.chip))
                    .clickable(role = Role.Button) {
                        onChange(before)
                        undo = null
                    }
                    .padding(horizontal = 12.dp, vertical = 14.dp),
            )
        }
    }
    Group(icons = false) {
        if (replies.items.isEmpty()) {
            Text(
                stringResource(R.string.quick_replies_none),
                color = Colors.muted,
                fontSize = TextStyles.body,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(16.dp),
            )
        }
        replies.items.forEachIndexed { i, reply ->
            QuickReplyRow(
                reply = reply,
                index = i,
                last = i == replies.items.lastIndex,
                onEdit = { onEditing(i) },
                onMove = { by ->
                    // The list changed again: Undo would take this back too, so it goes.
                    undo = null
                    onChange(replies.move(i, by))
                },
            )
        }
    }
    Group {
        SheetItem(
            label = stringResource(R.string.quick_replies_add),
            icon = R.drawable.ic_add,
            detail = if (replies.canAdd) null else stringResource(R.string.quick_replies_full),
            enabled = replies.canAdd,
            keepOpen = true,
            onClick = { onEditing(NEW_QUICK_REPLY) },
        )
        // The app's own replies, put back at the end of the list, when any have gone.
        val missing = QuickReplies.DEFAULTS.filter { it !in replies.items }
        if (missing.isNotEmpty()) {
            SheetItem(
                label = stringResource(R.string.quick_replies_restore),
                icon = R.drawable.ic_restart,
                enabled = replies.canAdd,
                keepOpen = true,
                onClick = {
                    undo = null
                    onChange(missing.fold(replies) { list, reply -> list.add(reply) })
                },
            )
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun QuickReplyRow(reply: String, index: Int, last: Boolean, onEdit: () -> Unit, onMove: (Int) -> Unit) {
    val name = QuickReplies.short(reply)
    val up = stringResource(R.string.arrange_move_up, name)
    val down = stringResource(R.string.arrange_move_down, name)
    val edit = stringResource(R.string.quick_replies_edit)
    val actions = buildList {
        if (index > 0) add(CustomAccessibilityAction(up) { onMove(-1); true })
        if (!last) add(CustomAccessibilityAction(down) { onMove(1); true })
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            reply,
            color = Colors.ink,
            fontSize = TextStyles.body,
            fontFamily = FontFamily.Monospace,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp)
                .combinedClickable(role = Role.Button, onClickLabel = edit, onClick = onEdit)
                .semantics { customActions = actions }
                .padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 8.dp),
        )
        // At an end, greyed out and in place, so the rows' buttons line up.
        RoundButton(R.drawable.ic_arrow_up, up, { onMove(-1) }, size = 48.dp, tint = if (index > 0) Colors.muted else Colors.line, enabled = index > 0)
        RoundButton(R.drawable.ic_arrow_down, down, { onMove(1) }, size = 48.dp, tint = if (!last) Colors.muted else Colors.line, enabled = !last)
        Spacer(Modifier.width(4.dp))
    }
}

/** The quick replies' detail on Settings' row: the first few, as they read. */
internal fun quickRepliesDetail(replies: QuickReplies): String? =
    replies.items.take(3).joinToString(", ") { QuickReplies.short(it, max = 12) }.ifEmpty { null }
