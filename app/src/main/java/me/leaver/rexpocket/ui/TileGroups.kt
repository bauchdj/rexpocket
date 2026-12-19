package me.leaver.rexpocket.ui

import android.app.Application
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
import me.leaver.rexpocket.core.Connectable

/** What a tile's item is called, a host's label or the tailnet's name; null once it is gone. */
@Composable
private fun rememberTileNames(): (Connectable) -> String? {
    val app = LocalContext.current.applicationContext as Application
    return remember(app) { { item: Connectable -> Connections.of(app).nameOf(item) } }
}

/**
 * A host's or the tailnet's Quick Settings group; [name] is what its tile is called in Quick
 * Settings. On a tile: "On tile N" with Change… (the picker, for that tile) and Remove from tile. On
 * none: Add a tile, which binds a free one and, on Android 13 and later, asks to put it in Quick
 * Settings; with all three taken, a Replace row per tile, naming what it shows now.
 */
@Composable
internal fun SheetScope.TileGroup(item: Connectable, name: String) {
    val context = LocalContext.current
    val nameOf = rememberTileNames()
    val version by TileStore.changes.collectAsState()
    val slots = remember(item, version) { TileStore(context).all() }
    val slot = slots.indexOf(item).takeIf { it >= 0 }?.plus(1)
    var full by remember(item) { mutableStateOf(false) }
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
                onClick = { TileStore.remove(context, item) },
            )
        } else {
            SheetItem(
                label = stringResource(R.string.tile_add),
                icon = R.drawable.ic_add,
                keepOpen = true,
                onClick = { full = TileStore.add(context, item, name) == null },
            )
            if (full || slots.none { it == null }) {
                for (n in 1..TileStore.SLOTS) {
                    val now = slots[n - 1]?.let(nameOf) ?: stringResource(R.string.tile_item_gone)
                    SheetItem(
                        label = stringResource(R.string.tile_replace, n, now),
                        icon = R.drawable.ic_swap,
                        keepOpen = true,
                        onClick = {
                            TileStore.assign(context, n, item)
                            TileStore.requestAdd(context, n, item, name)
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
internal fun SheetScope.TileSlotsGroup() {
    val context = LocalContext.current
    val nameOf = rememberTileNames()
    val version by TileStore.changes.collectAsState()
    val slots = remember(version) { TileStore(context).all() }
    Group(stringResource(R.string.tile_group_all)) {
        for (n in 1..TileStore.SLOTS) {
            val on = slots[n - 1]
            val name = on?.let { nameOf(it) ?: stringResource(R.string.tile_item_gone) } ?: stringResource(R.string.tile_free)
            SheetItem(
                label = stringResource(R.string.tile_slot_item, n, name),
                icon = TileStore.iconOf(on),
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
