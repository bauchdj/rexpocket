package me.leaver.rexpocket.ui

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.QuickReplies
import java.util.concurrent.ConcurrentHashMap

// The prompt composer, which a Needs you row's Reply opens for a longer prompt, and the quick
// replies' chips it and Reply's dialog share.

/**
 * The drafts of the prompt composer, by host and pane: what was written and not sent stays with its
 * pane while the app runs, so leaving the composer, or the pane, loses nothing. Not stored: a draft
 * is for this sitting. The composer's Return after is the person's choice per host, kept in [prefs]
 * when there are any, so it does not go back on at every opening.
 */
class PromptDrafts(private val prefs: SharedPreferences? = null) {
    private val drafts = ConcurrentHashMap<String, String>()
    private val enter = ConcurrentHashMap<String, Boolean>()

    operator fun get(key: String): String = drafts[key].orEmpty()

    operator fun set(key: String, text: String) {
        if (text.isEmpty()) drafts.remove(key) else drafts[key] = text
    }

    /** Whether the composer presses Return after sending, on [hostId]; on until the person turns it off. */
    fun enterAfter(hostId: String?): Boolean {
        val host = hostId.orEmpty()
        return enter[host] ?: prefs?.getBoolean(ENTER_KEY + host, true) ?: true
    }

    fun setEnterAfter(hostId: String?, on: Boolean) {
        val host = hostId.orEmpty()
        enter[host] = on
        prefs?.edit()?.putBoolean(ENTER_KEY + host, on)?.apply()
    }

    companion object {
        fun key(hostId: String?, blockId: String) = "${hostId.orEmpty()}/$blockId"

        private const val ENTER_KEY = "composer_enter_after_"
    }
}

/**
 * A longer prompt, written in a field of its own and sent to the pane in one paste - bracketed when
 * the program turned bracketed paste on, as Rex's paste event is, so an agent takes the lines as one
 * prompt rather than one per line - then Return, unless [enterAfter] is switched off; the switch
 * is the person's, kept by [onEnterAfter]. The draft is [draft]'s and goes back to it with every
 * change; the caller clears it once Rex has the prompt, so a send that fails keeps it. Clear can be
 * taken back: Restore puts the text back until something new is typed. Quick replies put their
 * text in, and [onEditReplies] opens Settings › Terminal › Quick replies from here.
 */
@Composable
internal fun PromptComposer(
    /** The pane it goes to, as the person knows it. */
    target: String,
    draft: String,
    onDraft: (String) -> Unit,
    quickReplies: List<String>,
    onSend: (text: String, enter: Boolean) -> Unit,
    onDismiss: () -> Unit,
    enterAfter: Boolean = true,
    onEnterAfter: (Boolean) -> Unit = {},
    onEditReplies: (() -> Unit)? = null,
) {
    var text by remember { mutableStateOf(draft) }
    var enter by rememberSaveable { mutableStateOf(enterAfter) }
    // What Clear took, while Restore can still put it back.
    var cleared by rememberSaveable { mutableStateOf<String?>(null) }
    fun change(next: String) {
        text = next
        onDraft(next)
        if (next.isNotEmpty()) cleared = null
    }
    ActionSheet(onDismiss = onDismiss, title = stringResource(R.string.composer_title)) {
        val sheet = this
        Column(Modifier.imePadding()) {
            Text(
                stringResource(R.string.composer_for, target),
                color = Colors.muted,
                fontSize = TextStyles.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
            )
            Field(
                hint = stringResource(R.string.composer_hint),
                value = text,
                autoFocus = true,
                singleLine = false,
                minLines = 5,
                onChange = ::change,
            )
            if (quickReplies.isNotEmpty()) {
                QuickReplyChips(quickReplies) { reply -> change(joinReply(text, reply)) }
            }
            // The way to the quick replies from where they are used, with none or many.
            if (onEditReplies != null) {
                Text(
                    stringResource(R.string.quick_replies_edit_all),
                    color = Colors.accent,
                    fontSize = TextStyles.label,
                    modifier = Modifier.padding(top = 4.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.chip))
                        .clickable(role = Role.Button) { sheet.close(onEditReplies) }
                        .padding(horizontal = 4.dp, vertical = 14.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 56.dp).clip(RoundedCornerShape(Radius.card))
                    .background(Colors.surface)
                    .toggleable(value = enter, role = Role.Switch) {
                        enter = it
                        onEnterAfter(it)
                    }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.composer_enter_after), color = Colors.ink, fontSize = TextStyles.body)
                    if (!enter) Text(stringResource(R.string.composer_enter_after_body), color = Colors.muted, fontSize = TextStyles.label)
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = enter, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = Colors.accent))
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                val restore = cleared
                if (restore != null && text.isEmpty()) {
                    val spoken = stringResource(R.string.composer_restore_a11y)
                    RowButton(
                        stringResource(R.string.composer_restore),
                        { change(restore) },
                        modifier = Modifier.semantics { contentDescription = spoken },
                    )
                } else {
                    RowButton(
                        stringResource(R.string.composer_clear),
                        {
                            val was = text
                            change("")
                            cleared = was
                        },
                        enabled = text.isNotEmpty(),
                    )
                }
                Spacer(Modifier.width(8.dp))
                PrimaryButton(stringResource(R.string.composer_send), modifier = Modifier.weight(1f), enabled = text.isNotBlank()) {
                    val sent = text
                    sheet.close { onSend(sent, enter) }
                }
            }
        }
    }
}

/** What a quick reply put into [text] makes: after what is there, or alone. */
internal fun joinReply(text: String, reply: String): String = when {
    text.isBlank() -> reply
    text.endsWith("\n") || text.endsWith(" ") -> text + reply
    else -> "$text $reply"
}

/**
 * The quick replies as chips, each a 48 dp target that puts its text in the field above (the
 * composer's, Reply's). TalkBack says so, with the whole reply.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun QuickReplyChips(replies: List<String>, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    FlowRow(
        modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (reply in replies) {
            val spoken = stringResource(R.string.quick_reply_insert, reply)
            // The whole 48 dp takes the tap; the chip drawn in it is the size of its text.
            Box(
                Modifier.heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = { onPick(reply) })
                    .semantics { contentDescription = spoken },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    QuickReplies.short(reply, max = 24),
                    color = Colors.ink,
                    fontSize = TextStyles.label,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(Radius.chip)).background(Colors.key).padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }
        }
    }
}

/** The pane a Needs you row's Reply answers, and the name its dialog calls it by. */
internal data class ReplyTarget(val hostId: String, val sessionId: String, val blockId: String, val title: String)

/**
 * A reply to a waiting program: what is typed, then Return, as a notification's Reply sends it. The
 * quick replies under the field put their text in it; Compose takes what is there to the composer,
 * for a longer prompt.
 */
@Composable
internal fun ReplyDialog(
    title: String,
    onDismiss: () -> Unit,
    quickReplies: List<String> = emptyList(),
    onCompose: ((String) -> Unit)? = null,
    onSend: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Colors.surface,
        title = { Text(title, color = Colors.ink) },
        text = {
            Column {
                Field(stringResource(R.string.alerts_reply), text, autoFocus = true) { text = it }
                if (quickReplies.isNotEmpty()) QuickReplyChips(quickReplies) { text = joinReply(text, it) }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (text.isNotBlank()) onSend(text) else onDismiss() }) {
                Text(stringResource(R.string.home_reply_send), color = Colors.accent)
            }
        },
        dismissButton = {
            Row {
                if (onCompose != null) TextButton(onClick = { onCompose(text) }) { Text(stringResource(R.string.home_reply_compose), color = Colors.accent) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = Colors.muted) }
            }
        },
    )
}
