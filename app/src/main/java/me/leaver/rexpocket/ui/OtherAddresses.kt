package me.leaver.rexpocket.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.HostRoute
import me.leaver.rexpocket.core.HostRoutes
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.RouteSkip
import me.leaver.rexpocket.data.SavedHost

/** The words for why one of a host's other addresses is not dialed. */
@Composable
internal fun skipText(skip: RouteSkip): String = stringResource(
    when (skip) {
        RouteSkip.Unreadable -> R.string.other_address_unreadable
        RouteSkip.OtherKind -> R.string.other_address_other_kind
        RouteSkip.Weaker -> R.string.other_address_weaker
        RouteSkip.Same -> R.string.other_address_same
    },
)

/** What is typed in Other addresses' field and not added yet, as Save finds it. */
internal sealed interface PendingAddress {
    /** Nothing typed, or an address the list has already. */
    data object None : PendingAddress

    /** An address Save adds to the end of the list, as the phone writes it. */
    data class Ready(val address: String) : PendingAddress

    /** Not an address: Save waits until it is fixed or cleared. */
    data object Unreadable : PendingAddress
}

/** [typed] as Add would take it, given the list and the main address ([main], null while it is not one). */
internal fun pendingAddress(typed: String, fallbacks: List<String>, main: HostRoute?, sshUser: String): PendingAddress {
    val text = typed.trim()
    if (text.isEmpty()) return PendingAddress.None
    val parsed = main?.let { HostRoutes.fallback(text, it, sshUser) }
    if (parsed?.second == RouteSkip.Unreadable) return PendingAddress.Unreadable
    val key = parsed?.first?.key ?: text
    if (fallbacks.any { it.equals(text, ignoreCase = true) || it.equals(key, ignoreCase = true) }) return PendingAddress.None
    return PendingAddress.Ready(key)
}

/** The address [state] uses when it is not [host]'s own, as the person reads it; null on its own address. */
internal fun otherAddressInUse(host: SavedHost, state: PocketState): String? =
    state.endpointLabel.takeIf { it.isNotBlank() && host.fallbacks.isNotEmpty() && it != host.mainRoute().endpoint.label() }

/**
 * [phaseText] with which of the host's other addresses it is on: Live on one, or trying one again
 * after a drop. A first connection already says the address it dials.
 */
@Composable
internal fun hostStatusText(host: SavedHost, state: PocketState): String {
    val text = phaseText(state)
    val other = otherAddressInUse(host, state) ?: return text
    return when (state.phase) {
        Phase.Live -> text + " · " + stringResource(R.string.host_via_other, other)
        Phase.Reconnecting -> text + " · " + stringResource(R.string.host_trying_other, other)
        else -> text
    }
}

/**
 * The host dialog's Other addresses: Try other addresses, then each address in the order it is
 * tried, with Move up, Move down and Remove (buttons, and TalkBack actions on the row), and a field
 * to add one. [main] is the host's own address as typed, which decides what the others may be.
 * The field's text is the dialog's ([adding]), so Save can add an address typed and not added.
 */
@Composable
internal fun OtherAddressesEditor(
    fallbacks: List<String>,
    tryOthers: Boolean,
    main: HostRoute?,
    sshUser: String,
    onChange: (List<String>) -> Unit,
    onTryOthers: (Boolean) -> Unit,
    adding: String,
    onAdding: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.other_addresses_title), color = Colors.ink, fontSize = TextStyles.body)
        if (fallbacks.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.card))
                    .toggleable(value = tryOthers, role = Role.Switch) { onTryOthers(it) }
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.other_addresses_try), color = Colors.ink, fontSize = TextStyles.label, modifier = Modifier.weight(1f))
                Switch(checked = tryOthers, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = Colors.accent))
            }
        }
        Text(
            stringResource(if (main?.endpoint?.viaSsh == true) R.string.other_addresses_hint_ssh else R.string.other_addresses_hint),
            color = Colors.muted,
            fontSize = TextStyles.label,
        )
        val up = stringResource(R.string.other_address_up)
        val down = stringResource(R.string.other_address_down)
        val remove = stringResource(R.string.other_address_remove)
        fallbacks.forEachIndexed { i, raw ->
            fun move(to: Int) = onChange(fallbacks.toMutableList().apply { add(to, removeAt(i)) })
            val skip = main?.let { HostRoutes.fallback(raw, it, sshUser).second }
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                    customActions = listOfNotNull(
                        CustomAccessibilityAction(up) { move(i - 1); true }.takeIf { i > 0 },
                        CustomAccessibilityAction(down) { move(i + 1); true }.takeIf { i < fallbacks.lastIndex },
                        CustomAccessibilityAction(remove) { onChange(fallbacks.filterIndexed { j, _ -> j != i }); true },
                    )
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${i + 1}. $raw", color = if (skip == null && tryOthers) Colors.ink else Colors.muted, fontSize = TextStyles.label)
                    if (skip != null) Text(skipText(skip), color = Colors.amber, fontSize = TextStyles.label)
                }
                IconButton(onClick = { move(i - 1) }, enabled = i > 0, modifier = Modifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_up), contentDescription = up, tint = if (i > 0) Colors.accent else Colors.muted)
                }
                IconButton(onClick = { move(i + 1) }, enabled = i < fallbacks.lastIndex, modifier = Modifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_down), contentDescription = down, tint = if (i < fallbacks.lastIndex) Colors.accent else Colors.muted)
                }
                IconButton(onClick = { onChange(fallbacks.filterIndexed { j, _ -> j != i }) }, modifier = Modifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = remove, tint = Colors.danger)
                }
            }
        }
        val parsedNew = adding.trim().takeIf { it.isNotEmpty() }?.let { text -> main?.let { HostRoutes.fallback(text, it, sshUser) } }
        val canAdd = adding.isNotBlank() && fallbacks.none { it.equals(adding.trim(), ignoreCase = true) } && parsedNew?.second != RouteSkip.Unreadable
        fun add() {
            if (!canAdd) return
            // Kept as the phone writes addresses, so the list reads the same as an import's.
            onChange(fallbacks + (parsedNew?.first?.key ?: adding.trim()))
            onAdding("")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Field(
                    stringResource(R.string.other_address_field),
                    adding,
                    placeholder = stringResource(if (main?.endpoint?.viaSsh == true) R.string.other_address_placeholder_ssh else R.string.other_address_placeholder),
                    imeAction = ImeAction.Done,
                    onDone = { add() },
                ) { onAdding(it) }
            }
            TextButton(onClick = { add() }, enabled = canAdd, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.other_address_add), color = if (canAdd) Colors.accent else Colors.muted)
            }
        }
        parsedNew?.second?.let { Text(skipText(it), color = Colors.amber, fontSize = TextStyles.label) }
    }
}
