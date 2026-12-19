package me.leaver.rexpocket.ui

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.FileUpload
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.WindowInfo
import me.leaver.rexpocket.data.SavedHost

/** A file another app shared: its content URI, the name the desktop will see, and its size when the app said. */
data class SharedFile(val uri: Uri, val name: String, val size: Long?)

/** What another app shared: files to upload, or else text to paste. */
data class ShareRequest(val text: String?, val files: List<SharedFile>) {
    /** A file Rex would refuse, so there is no point in sending any of it. */
    val tooLarge: Boolean get() = files.any { tooLargeForRex(it.size) }
}

/** Whether a file of [size] bytes is over what Rex takes; a size the sharing app did not say is left for the upload to check. */
internal fun tooLargeForRex(size: Long?): Boolean = size != null && size > FileUpload.MAX_BYTES

/** The pane a share goes to. */
data class ShareTarget(val hostId: String, val sessionId: String, val blockId: String)

/** A share waiting for its tap, the pane it would go to, and whether the pane picker is open. */
data class ShareOffer(val request: ShareRequest, val target: ShareTarget?, val choosing: Boolean)

/**
 * Only another app's `content:` URI is taken. A `file:` URI could name this app's private files,
 * and an authority of its own package is its own provider; a crafted share must not be able to make
 * the app read either and send it to a pane.
 */
internal fun takesSharedUri(scheme: String?, authority: String?, ownPackage: String): Boolean =
    scheme == ContentResolver.SCHEME_CONTENT && authority?.startsWith(ownPackage) != true

/**
 * Reads an `ACTION_SEND` or `ACTION_SEND_MULTIPLE` intent. Files win over text: an image with a
 * caption uploads the image.
 */
internal fun readShare(context: Context, intent: Intent): ShareRequest? {
    val uris = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> return null
    }.filter { takesSharedUri(it.scheme, it.authority, context.packageName) }.distinct()
    val files = uris.map { SharedFile(it, uploadName(context, it), sharedSize(context, it)) }
    val text = if (files.isEmpty()) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotEmpty() } else null
    if (files.isEmpty() && text == null) return null
    return ShareRequest(text, files)
}

private fun sharedSize(context: Context, uri: Uri): Long? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
    }
}.getOrNull()

/** The tab holding [target]'s pane in [state], or null while it is not known (the host is not live yet) or the pane is gone. */
internal fun shareWindow(state: PocketState?, target: ShareTarget?): WindowInfo? {
    if (state == null || target == null) return null
    return state.views[target.sessionId]?.windows?.firstOrNull { window -> window.blocks.any { it.id == target.blockId } }
}

/** Whether Send does anything: the host is live, the pane is still there, and Rex would take every file. */
internal fun ShareOffer.canSend(state: PocketState?): Boolean =
    state?.phase == Phase.Live && shareWindow(state, target) != null && !request.tooLarge

/**
 * The sheet a share opens: what came in, the pane it goes to (host, session, tab), the connection
 * while it comes up, and Send, which is the only way anything reaches the pane. "Choose another"
 * opens the picker, which is also where the sheet starts when no pane is remembered.
 */
@Composable
internal fun ShareSheet(
    offer: ShareOffer,
    hosts: List<SavedHost>,
    states: Map<String, PocketState>,
    onSend: () -> Unit,
    onChoose: (Boolean) -> Unit,
    onPick: (ShareTarget) -> Unit,
    onConnect: (SavedHost) -> Unit,
    onCancel: () -> Unit,
) {
    // The picker reached from the offer has a way back to it; one the sheet starts on has not.
    val back = offer.choosing && offer.target != null
    ActionSheet(
        onDismiss = onCancel,
        title = if (back) null else stringResource(if (offer.choosing) R.string.share_pick else R.string.share_title),
    ) {
        if (offer.choosing) {
            SharePicker(hosts, states, offer.target, onPick, onConnect, onBack = { onChoose(false) }.takeIf { back })
        } else {
            ShareOfferRows(offer, hosts, states, onSend, onChoose = { onChoose(true) })
        }
    }
}

@Composable
private fun SheetScope.ShareOfferRows(
    offer: ShareOffer,
    hosts: List<SavedHost>,
    states: Map<String, PocketState>,
    onSend: () -> Unit,
    onChoose: () -> Unit,
) {
    val context = LocalContext.current
    val request = offer.request
    val target = offer.target
    val state = target?.let { states[it.hostId] }
    val live = state?.phase == Phase.Live
    val view = target?.let { state?.views?.get(it.sessionId) }
    val window = shareWindow(state, target)
    // Once live, a pane that is gone is no target: the picker says what is left.
    val gone = live && window == null
    val where = listOfNotNull(
        hosts.firstOrNull { it.id == target?.hostId }?.label,
        view?.label ?: state?.sessions?.firstOrNull { it.id == target?.sessionId }?.label,
        if (state != null && view != null && window != null) tabTitle(view, window, state).text else null,
    ).joinToString(" · ")
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        val what = when {
            request.files.size == 1 -> request.files.first().let { file ->
                file.name + (file.size?.let { " · " + Formatter.formatShortFileSize(context, it) } ?: "")
            }
            request.files.isNotEmpty() -> pluralStringResource(R.plurals.share_files, request.files.size, request.files.size)
            else -> request.text.orEmpty()
        }
        Text(what, color = Colors.ink, fontSize = TextStyles.body, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Text(
            stringResource(if (request.files.isEmpty()) R.string.share_pastes else R.string.share_uploads),
            color = Colors.muted,
            fontSize = TextStyles.label,
        )
        if (request.tooLarge) Text(stringResource(R.string.share_too_large), color = Colors.danger, fontSize = TextStyles.label)
        Text(
            if (gone) stringResource(R.string.share_pane_gone) else stringResource(R.string.share_to, where),
            color = if (gone) Colors.danger else Colors.ink,
            fontSize = TextStyles.body,
            modifier = Modifier.padding(top = 12.dp),
        )
        if (state != null && !live) {
            val problem = state.problem
            if (problem != null) {
                Text(problemText(problem, state.endpointLabel), color = Colors.danger, fontSize = TextStyles.label)
            } else {
                Text(phaseText(state), color = Colors.muted, fontSize = TextStyles.label)
            }
        }
    }
    Group {
        SheetItem(
            stringResource(if (request.files.isEmpty()) R.string.share_paste else R.string.share_send),
            Colors.accent,
            icon = if (request.files.isEmpty()) R.drawable.ic_paste else R.drawable.ic_share,
            keepOpen = true,
            enabled = offer.canSend(state),
            onClick = onSend,
        )
        SheetItem(stringResource(R.string.share_choose), icon = R.drawable.ic_swap, keepOpen = true, onClick = onChoose)
    }
}

/**
 * Every pane the phone can send to: the sessions, tabs and panes of the hosts that are live, and
 * the other hosts, which connect when tapped so their panes can be listed.
 */
@Composable
private fun SheetScope.SharePicker(
    hosts: List<SavedHost>,
    states: Map<String, PocketState>,
    current: ShareTarget?,
    onPick: (ShareTarget) -> Unit,
    onConnect: (SavedHost) -> Unit,
    onBack: (() -> Unit)?,
) {
    if (onBack != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundButton(
                R.drawable.ic_back,
                stringResource(R.string.action_back),
                onBack,
                plate = Colors.key,
                size = 38.dp,
                iconSize = 20.dp,
            )
            Text(
                stringResource(R.string.share_pick),
                color = Colors.ink,
                fontSize = TextStyles.title,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp, end = 16.dp),
            )
        }
    }
    if (hosts.isEmpty()) {
        Text(stringResource(R.string.share_no_hosts), color = Colors.muted, fontSize = TextStyles.body, modifier = Modifier.padding(16.dp))
    }
    hosts.forEach { host ->
        val state = states[host.id]
        if (state == null || state.phase != Phase.Live) {
            Group {
                SheetItem(
                    host.label,
                    icon = R.drawable.ic_host,
                    detail = if (state == null) stringResource(R.string.share_connect) else phaseText(state),
                    keepOpen = true,
                    // Tapping a host that is on its way up would only start it over.
                    enabled = state == null || state.phase == Phase.Idle || state.phase == Phase.Failed,
                ) { onConnect(host) }
            }
            return@forEach
        }
        state.sessions.forEach { session ->
            val view = state.views[session.id] ?: return@forEach
            Group(label = "${host.label} · ${view.label}") {
                if (view.windows.isEmpty()) {
                    SheetItem(stringResource(R.string.no_tabs), enabled = false) {}
                }
                view.windows.forEach { window ->
                    val tab = tabTitle(view, window, state).text
                    window.blocks.forEachIndexed { index, block ->
                        val label = if (window.blocks.size == 1) {
                            tab
                        } else {
                            "$tab · ${index + 1} ${paneTitle(block, state.blockStatus[block.id], state.programs[block.id])}"
                        }
                        SheetItem(label, marked = current?.blockId == block.id, keepOpen = true) {
                            onPick(ShareTarget(host.id, session.id, block.id))
                        }
                    }
                }
            }
        }
    }
}
