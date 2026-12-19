package me.leaver.rexpocket.ui

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.R
import me.leaver.rexpocket.alerts.TileStore
import me.leaver.rexpocket.data.SavedHost

/** A host's name as a tile shows it. */
private fun SavedHost.tileLabel(): String = label.ifBlank { host }

/**
 * A host's Quick Settings group. On a tile: "On tile N" with Change… (the picker, for that tile) and
 * Remove from tile. On none: Add a tile, which binds a free one and, on Android 13 and later, asks to
 * put it in Quick Settings; with all three taken, a Replace row per tile, naming what it shows now.
 */
@Composable
internal fun SheetScope.TileGroup(host: SavedHost, hosts: List<SavedHost>) {
    val context = LocalContext.current
    val version by TileStore.changes.collectAsState()
    val slots = remember(host.id, version) { TileStore(context).slots() }
    val slot = slots.slotOf(host.id)
    var full by remember(host.id) { mutableStateOf(false) }
    // "On tile N" once Android said the tile is in Quick Settings; until then only bound to it.
    val added = remember(slot, version) { slot?.let { TileStore(context).added(it) } }
    Group(stringResource(R.string.conn_group_tile)) {
        if (slot != null) {
            SheetItem(
                label = stringResource(if (added == true) R.string.tile_added else R.string.tile_bound, slot),
                icon = R.drawable.ic_check,
                detail = stringResource(R.string.tile_change),
                keepOpen = true,
                onClick = { context.startActivity(TileStore.pickerIntent(context, slot).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            )
            SheetItem(
                label = stringResource(R.string.tile_remove),
                icon = R.drawable.ic_close,
                keepOpen = true,
                onClick = { TileStore.remove(context, host.id) },
            )
        } else {
            SheetItem(
                label = stringResource(R.string.tile_add),
                icon = R.drawable.ic_add,
                keepOpen = true,
                onClick = { full = TileStore.add(context, host.id, host.tileLabel()) == null },
            )
            if (full || slots.hosts.none { it == null }) {
                for (n in 1..TileStore.SLOTS) {
                    val now = slots.hosts[n - 1]?.let { id -> hosts.firstOrNull { it.id == id }?.tileLabel() } ?: stringResource(R.string.tile_item_gone)
                    SheetItem(
                        label = stringResource(R.string.tile_replace, n, now),
                        icon = R.drawable.ic_swap,
                        keepOpen = true,
                        onClick = {
                            TileStore.assign(context, n, host.id)
                            TileStore.requestAdd(context, n, host.tileLabel())
                            full = false
                        },
                    )
                }
            }
        }
    }
    TileNote(
        if (slot == null) {
            stringResource(if (full) R.string.tile_slots_full else R.string.tile_add_body)
        } else {
            when {
                added == true -> stringResource(R.string.tile_add_body)
                added == false -> stringResource(R.string.tile_not_added, slot)
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> stringResource(R.string.tile_add_manual, slot)
                else -> stringResource(R.string.tile_add_body)
            }
        },
    )
}

/**
 * Settings › Background and notifications › Quick Settings tiles: the three tiles, each with what
 * it shows, Change… (the picker) and Clear.
 */
@Composable
internal fun SheetScope.TileSlotsGroup(hosts: List<SavedHost>) {
    val context = LocalContext.current
    val version by TileStore.changes.collectAsState()
    val slots = remember(version) { TileStore(context).slots() }
    Group(stringResource(R.string.tile_group_all)) {
        for (n in 1..TileStore.SLOTS) {
            val on = slots.hosts[n - 1]
            val name = on?.let { id -> hosts.firstOrNull { it.id == id }?.tileLabel() ?: stringResource(R.string.tile_item_gone) }
                ?: stringResource(R.string.tile_free)
            SheetItem(
                label = stringResource(R.string.tile_slot_item, n, name),
                icon = R.drawable.ic_host,
                detail = stringResource(R.string.tile_change),
                keepOpen = true,
                onClick = { context.startActivity(TileStore.pickerIntent(context, n).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            )
            if (on != null) {
                SheetItem(
                    label = stringResource(R.string.tile_clear_n, n),
                    icon = R.drawable.ic_close,
                    keepOpen = true,
                    onClick = { TileStore.assign(context, n, null) },
                )
            }
        }
    }
}

/** What a tile group's rows do not say, under the group. */
@Composable
private fun TileNote(text: String) {
    Text(
        text,
        color = Colors.muted,
        fontSize = TextStyles.label,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
