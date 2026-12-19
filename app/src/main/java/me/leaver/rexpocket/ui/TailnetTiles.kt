package me.leaver.rexpocket.ui

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.R
import me.leaver.rexpocket.alerts.TileStore
import me.leaver.rexpocket.core.Connectable

/**
 * The tailnet's Quick Settings group. On a tile: "On tile N" with Change… (the picker, for that
 * tile) and Remove from tile. On none: Add a tile, which binds a free one and, on Android 13 and
 * later, asks to put it in Quick Settings. [name] is what the tile is called there.
 */
@Composable
internal fun SheetScope.TileGroup(item: Connectable, name: String) {
    val context = LocalContext.current
    val version by TileStore.changes.collectAsState()
    val slot = remember(item, version) { TileStore(context).slotOf(item) }
    Group(stringResource(R.string.conn_group_tile)) {
        if (slot != null) {
            // "On tile N" once Android said the tile is in Quick Settings; until then only bound to it.
            val added = remember(slot, version) { TileStore(context).added(slot) }
            SheetItem(
                label = stringResource(if (added == true) R.string.tile_added else R.string.tile_bound, slot),
                icon = R.drawable.ic_check,
                detail = stringResource(R.string.tile_change),
                keepOpen = true,
            ) { context.startActivity(TileStore.pickerIntent(context, slot).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            SheetItem(stringResource(R.string.tile_remove), icon = R.drawable.ic_close, keepOpen = true) {
                TileStore.remove(context, item)
            }
            val hint = when {
                added == true -> stringResource(R.string.tile_add_body)
                added == false -> stringResource(R.string.tile_not_added, slot)
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> stringResource(R.string.tile_add_manual, slot)
                else -> stringResource(R.string.tile_add_body)
            }
            Text(hint, color = Colors.muted, fontSize = TextStyles.label, modifier = Modifier.padding(16.dp))
        } else {
            SheetItem(stringResource(R.string.tile_add), icon = R.drawable.ic_add, keepOpen = true) {
                // With all three taken by others, the picker says which one this takes.
                if (TileStore.add(context, item, name) == null) {
                    context.startActivity(TileStore.pickerIntent(context, 1).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            Text(stringResource(R.string.tile_add_body), color = Colors.muted, fontSize = TextStyles.label, modifier = Modifier.padding(16.dp))
        }
    }
}
