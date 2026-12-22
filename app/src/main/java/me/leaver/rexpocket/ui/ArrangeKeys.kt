package me.leaver.rexpocket.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.BarKey
import me.leaver.rexpocket.core.KeyArrangement
import me.leaver.rexpocket.core.KeyGroup
import me.leaver.rexpocket.core.KeyKind
import me.leaver.rexpocket.core.KeyPreset
import me.leaver.rexpocket.core.Pill
import kotlin.math.roundToInt

// Settings › Keyboard › Arrange keys: the key bar's keys on each of its pills, its key groups (Fn and
// the panels like it), and the pages to add keys and make groups.

/** The pages of Arrange keys, each shown in the sheet on its own; back goes up one. */
private sealed interface ArrangePage {
    data object Main : ArrangePage

    /** The catalogue for [pill], or for [group]'s panel when [group] is set. */
    data class Add(val pill: Pill, val group: String? = null) : ArrangePage

    data class Group(val id: String) : ArrangePage

    data object NewGroup : ArrangePage

    /** A name for a new empty group ([id] null), or for group [id]. */
    data class Name(val id: String?) : ArrangePage
}

/** A question over the page: whether to delete a group or reset the bar. */
private sealed interface ArrangeDialog {
    data class Delete(val id: String) : ArrangeDialog

    data object Reset : ArrangeDialog
}

/** A change to the arrangement, made on the one that is current when it runs. */
private typealias Change = ((KeyArrangement) -> KeyArrangement) -> Unit

/**
 * Arrange keys: the left pill's keys, the key pill's keys in their order, the key groups, the right
 * pill's keys, and Reset. Any key may sit on any pill, and a pill may be empty. A key row has a
 * handle to drag it to its place, up and down for one step (and for TalkBack, where a drag is
 * awkward), and remove; the keyboard key has a lock that says why it stays. Every change applies at
 * once. Each group, and each pill's "Add keys", is a page of the sheet; back goes up one page.
 */
@Composable
internal fun ArrangeKeysSheet(arrangement: KeyArrangement, onChange: (KeyArrangement) -> Unit, onDismiss: () -> Unit) {
    val current by rememberUpdatedState(arrangement)
    val commit by rememberUpdatedState(onChange)
    val change: Change = { make -> commit(make(current)) }
    var page by remember { mutableStateOf<ArrangePage>(ArrangePage.Main) }
    var dialog by remember { mutableStateOf<ArrangeDialog?>(null) }
    // A group deleted while its page or catalogue was open: back to the list.
    val shown = when (val p = page) {
        is ArrangePage.Group -> if (arrangement.group(p.id) == null) ArrangePage.Main else p
        is ArrangePage.Add -> if (p.group != null && arrangement.group(p.group) == null) ArrangePage.Main else p
        is ArrangePage.Name -> if (p.id != null && arrangement.group(p.id) == null) ArrangePage.Main else p
        else -> p
    }
    val up: ArrangePage = when (shown) {
        is ArrangePage.Add -> if (shown.group != null) ArrangePage.Group(shown.group) else ArrangePage.Main
        is ArrangePage.Name -> if (shown.id != null) ArrangePage.Group(shown.id) else ArrangePage.NewGroup
        else -> ArrangePage.Main
    }
    BackHandler(enabled = shown != ArrangePage.Main) { page = up }
    val title = when (shown) {
        ArrangePage.Main -> stringResource(R.string.arrange_title)
        is ArrangePage.Add -> stringResource(
            R.string.arrange_add_to,
            arrangement.group(shown.group.orEmpty())?.name ?: placeName(shown.pill),
        )
        is ArrangePage.Group -> arrangement.group(shown.id)?.name.orEmpty()
        ArrangePage.NewGroup -> stringResource(R.string.arrange_new_group)
        is ArrangePage.Name -> stringResource(if (shown.id == null) R.string.arrange_empty_group else R.string.arrange_rename)
    }
    ActionSheet(onDismiss = onDismiss) {
        // Header row with back arrow (subpages), centered title, and circular close button
        Box(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp)) {
            if (shown != ArrangePage.Main) {
                RoundButton(
                    R.drawable.ic_back,
                    stringResource(R.string.action_back),
                    { page = up },
                    plate = Colors.key,
                    size = 38.dp,
                    iconSize = 20.dp,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
            Text(
                title,
                color = Colors.ink,
                fontSize = TextStyles.title,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 52.dp),
            )
            RoundButton(
                R.drawable.ic_close,
                stringResource(R.string.action_close),
                { close {} },
                plate = Colors.key,
                size = 38.dp,
                iconSize = 20.dp,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
        when (shown) {
            ArrangePage.Main -> MainPage(arrangement, change, onPage = { page = it }, onDialog = { dialog = it })
            is ArrangePage.Add -> AddKeysPage(arrangement, shown, change)
            is ArrangePage.Group -> GroupPage(arrangement, arrangement.group(shown.id)!!, change, onPage = { page = it }, onDialog = { dialog = it })
            ArrangePage.NewGroup -> NewGroupPage(arrangement, change, onPage = { page = it })
            is ArrangePage.Name -> NamePage(
                initial = shown.id?.let { arrangement.group(it)?.name }.orEmpty(),
            ) { name ->
                if (shown.id == null) {
                    val id = current.newGroupId()
                    val next = current.addGroup(name)
                    onChange(next)
                    page = if (next.group(id) != null) ArrangePage.Group(id) else ArrangePage.Main
                } else {
                    change { it.renameGroup(shown.id, name) }
                    page = ArrangePage.Group(shown.id)
                }
            }
        }
    }
    when (val d = dialog) {
        null -> Unit
        is ArrangeDialog.Delete -> ConfirmDialog(
            title = stringResource(R.string.arrange_delete_title, arrangement.group(d.id)?.name.orEmpty()),
            body = stringResource(R.string.arrange_delete_body),
            action = stringResource(R.string.action_delete),
            onDismiss = { dialog = null },
        ) {
            change { it.deleteGroup(d.id) }
            page = ArrangePage.Main
        }
        ArrangeDialog.Reset -> ConfirmDialog(
            title = stringResource(R.string.arrange_reset_title),
            body = stringResource(R.string.arrange_reset_body),
            action = stringResource(R.string.arrange_reset_confirm),
            onDismiss = { dialog = null },
        ) { onChange(KeyArrangement()) }
    }
}

@Composable
private fun placeName(pill: Pill): String = stringResource(
    when (pill) {
        Pill.Left -> R.string.arrange_group_left
        Pill.Keys -> R.string.arrange_group_keys
        Pill.Rest -> R.string.arrange_group_rest
    },
)

/** The list: each pill's keys in their order with Add keys, the key groups, and Reset. */
@Composable
private fun SheetScope.MainPage(
    arrangement: KeyArrangement,
    change: Change,
    onPage: (ArrangePage) -> Unit,
    onDialog: (ArrangeDialog) -> Unit,
) {
    @Composable
    fun SheetScope.PillRows(pill: Pill) {
        val order = arrangement.listed(pill)
        Group(placeName(pill)) {
            if (order.isEmpty()) {
                Text(
                    stringResource(R.string.arrange_pill_empty),
                    color = Colors.muted,
                    fontSize = TextStyles.label,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
            order.forEachIndexed { index, barKey ->
                key(barKey) {
                    ArrangeRow(
                        barKey = barKey,
                        name = keyName(barKey, arrangement),
                        supporting = when {
                            barKey is BarKey.Group -> arrangement.group(barKey.id)?.let { groupSummary(it, onBar = true) }
                            barKey.staysOnPill -> stringResource(R.string.arrange_always)
                            else -> null
                        },
                        // The keyboard key moves between pills but stays on one.
                        removable = !barKey.staysOnPill,
                        first = index == 0,
                        last = index == order.lastIndex,
                        onMove = { by -> change { it.move(barKey, by) } },
                        onRemove = { change { it.remove(barKey) } },
                    )
                }
            }
            // Every key may come to any pill, so each always has its Add keys.
            SheetItem(stringResource(R.string.arrange_add_keys), icon = R.drawable.ic_add, keepOpen = true, opens = true) { onPage(ArrangePage.Add(pill)) }
        }
    }
    PillRows(Pill.Left)
    PillRows(Pill.Keys)
    Group(stringResource(R.string.arrange_group_groups)) {
        for (group in arrangement.groupsInOrder()) {
            key(group.id) {
                SheetItem(
                    group.name,
                    icon = R.drawable.ic_command,
                    supporting = groupSummary(group, onBar = arrangement.has(group.key)),
                    keepOpen = true,
                    opens = true,
                ) { onPage(ArrangePage.Group(group.id)) }
            }
        }
        if (arrangement.canAddGroup) {
            SheetItem(stringResource(R.string.arrange_new_group), icon = R.drawable.ic_add, keepOpen = true, opens = true) { onPage(ArrangePage.NewGroup) }
        } else {
            UnavailableItem(
                stringResource(R.string.arrange_new_group),
                R.drawable.ic_add,
                stringResource(R.string.arrange_new_group_limit, KeyArrangement.MAX_GROUPS),
            )
        }
    }
    PillRows(Pill.Rest)
    Group {
        SheetItem(stringResource(R.string.arrange_reset), Colors.accent, icon = R.drawable.ic_restart, keepOpen = true) {
            // Groups the person made would go: ask first. A bar with only Fn resets at once.
            if (arrangement.groups.any { it.id != BarKey.FN_GROUP }) onDialog(ArrangeDialog.Reset) else change { KeyArrangement() }
        }
    }
}

/** A group's page: its keys in order, Add keys, then whether its key is on the bar, Rename, Delete. */
@Composable
private fun SheetScope.GroupPage(
    arrangement: KeyArrangement,
    group: KeyGroup,
    change: Change,
    onPage: (ArrangePage) -> Unit,
    onDialog: (ArrangeDialog) -> Unit,
) {
    Group(stringResource(R.string.arrange_group_panel)) {
        if (group.shown.isEmpty()) {
            Text(
                stringResource(R.string.arrange_group_empty),
                color = Colors.muted,
                fontSize = TextStyles.label,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            )
        }
        group.shown.forEachIndexed { index, barKey ->
            key(barKey) {
                ArrangeRow(
                    barKey = barKey,
                    name = keyName(barKey, arrangement),
                    supporting = if (arrangement.has(barKey)) stringResource(R.string.arrange_also_on_bar) else null,
                    // Any key comes off a panel, the keyboard key too: the pills keep theirs.
                    removable = true,
                    first = index == 0,
                    last = index == group.shown.lastIndex,
                    onMove = { by -> change { it.moveInGroup(group.id, barKey, by) } },
                    onRemove = { change { it.removeFromGroup(group.id, barKey) } },
                )
            }
        }
        SheetItem(stringResource(R.string.arrange_add_keys), icon = R.drawable.ic_add, keepOpen = true, opens = true) {
            onPage(ArrangePage.Add(Pill.Keys, group.id))
        }
    }
    Group {
        val onBar = arrangement.has(group.key)
        SheetItem(
            stringResource(R.string.arrange_on_bar),
            icon = R.drawable.ic_keyboard,
            detail = stringResource(if (onBar) R.string.arrange_on else R.string.arrange_off),
            keepOpen = true,
        ) { change { if (onBar) it.remove(group.key) else it.add(group.key, Pill.Keys) } }
        SheetItem(stringResource(R.string.arrange_rename), icon = R.drawable.ic_edit, keepOpen = true, opens = true) { onPage(ArrangePage.Name(group.id)) }
        SheetItem(stringResource(R.string.arrange_delete), Colors.danger, icon = R.drawable.ic_delete, keepOpen = true) {
            onDialog(ArrangeDialog.Delete(group.id))
        }
    }
}

/** New group: the presets, each made with one tap (or opened, once made), and an empty one. */
@Composable
private fun SheetScope.NewGroupPage(arrangement: KeyArrangement, change: Change, onPage: (ArrangePage) -> Unit) {
    Group(stringResource(R.string.arrange_presets)) {
        for (preset in KeyPreset.entries) {
            val made = arrangement.group(preset.id) != null
            val faces = preset.keys().map { keyFace(it) }
            SheetItem(
                preset.title,
                icon = R.drawable.ic_command,
                supporting = faces.joinToString(" "),
                detail = if (made) stringResource(R.string.arrange_preset_added) else null,
                keepOpen = true,
                opens = true,
            ) {
                if (!made) change { it.addPreset(preset) }
                onPage(ArrangePage.Group(preset.id))
            }
        }
    }
    Group {
        SheetItem(stringResource(R.string.arrange_empty_group), icon = R.drawable.ic_add, keepOpen = true, opens = true) { onPage(ArrangePage.Name(null)) }
    }
}

/**
 * Add keys: every key that may go in the place, as chips under their headings. A chip is a toggle -
 * checked when the key is there - and the page stays open, so a group fills with a run of taps. On a
 * pill's page a key on another pill says which, and a tap moves it here: a key sits on one pill.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetScope.AddKeysPage(arrangement: KeyArrangement, page: ArrangePage.Add, change: Change) {
    val group = page.group?.let { arrangement.group(it) }
    val keys = arrangement.catalogue(page.group)
    for ((kind, ofKind) in keys.groupBy { it.kind }) {
        Text(
            kindName(kind),
            color = Colors.muted,
            fontSize = TextStyles.label,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 8.dp),
        )
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (barKey in ofKind) {
                val face = keyFace(barKey, arrangement)
                val name = keyName(barKey, arrangement)
                if (group != null) {
                    KeyChip(face, name, barKey.pref, barKey in group.keys, elsewhere = null) { on ->
                        change { if (on) it.addToGroup(group.id, barKey) else it.removeFromGroup(group.id, barKey) }
                    }
                } else {
                    val on = arrangement.pillOf(barKey)
                    KeyChip(face, name, barKey.pref, on == page.pill, elsewhere = on?.takeIf { it != page.pill }) {
                        change { if (on == page.pill) it.remove(barKey) else it.add(barKey, page.pill) }
                    }
                }
            }
        }
    }
    Spacer(Modifier.size(8.dp))
}

/** A key's chip: checked when it is here; [elsewhere], the pill it is on instead, shown under its face. */
@Composable
private fun KeyChip(face: String, name: String, pref: String, checked: Boolean, elsewhere: Pill?, onChecked: (Boolean) -> Unit) {
    val state = when {
        checked -> stringResource(R.string.arrange_chip_added)
        elsewhere != null -> stringResource(R.string.arrange_chip_elsewhere, placeName(elsewhere))
        else -> stringResource(R.string.arrange_chip_not_added)
    }
    Box(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .clip(RoundedCornerShape(Radius.chip))
            .background(if (checked) Colors.keyOn else Colors.surface)
            .border(1.dp, if (checked) Colors.accent else Colors.line, RoundedCornerShape(Radius.chip))
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChecked)
            .semantics { contentDescription = name; stateDescription = state }
            .testTag("chip-$pref")
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                face,
                color = if (checked) Colors.accent else Colors.ink,
                fontSize = TextStyles.body,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
            if (elsewhere != null) {
                Text(pillShortName(elsewhere), color = Colors.muted, fontSize = TextStyles.label, maxLines = 1)
            }
        }
    }
}

/** A pill's name in a word, under a chip of a key on it. */
@Composable
private fun pillShortName(pill: Pill): String = stringResource(
    when (pill) {
        Pill.Left -> R.string.arrange_pill_short_left
        Pill.Keys -> R.string.arrange_pill_short_keys
        Pill.Rest -> R.string.arrange_pill_short_rest
    },
)

/**
 * One key in a list. Dragged by its handle, the row follows the finger and takes the place of each
 * row it passes half of; the handle takes the drag as soon as it passes the touch slop, before the
 * sheet's scroll or its drag to close can. [supporting] is a line under the name. [removable] is
 * the list's to say: a pill's keeps the keyboard key, a group's panel does not.
 */
@Composable
private fun ArrangeRow(
    barKey: BarKey,
    name: String,
    supporting: String?,
    removable: Boolean,
    first: Boolean,
    last: Boolean,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    val density = LocalDensity.current
    // A place in the list: this row and the hairline under it.
    var rowPx by remember { mutableFloatStateOf(with(density) { (ROW_HEIGHT + 1.dp).toPx() }) }
    var offset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val move by rememberUpdatedState(onMove)
    val canUp by rememberUpdatedState(!first)
    val canDown by rememberUpdatedState(!last)
    Row(
        Modifier.fillMaxWidth().heightIn(min = ROW_HEIGHT)
            .onSizeChanged { rowPx = it.height + with(density) { 1.dp.toPx() } }
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer { translationY = if (dragging) offset else 0f }
            .testTag("arrange-${barKey.pref}")
            .padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val dragLabel = stringResource(R.string.arrange_drag, name)
        Box(
            Modifier.size(TOUCH)
                .testTag("arrange-handle-${barKey.pref}")
                .semantics { contentDescription = dragLabel }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragging = true
                            offset = 0f
                        },
                        onDragEnd = { dragging = false; offset = 0f },
                        onDragCancel = { dragging = false; offset = 0f },
                    ) { change, dy ->
                        change.consume()
                        offset += dy
                        val steps = (offset / rowPx).roundToInt()
                        val allowed = when {
                            steps < 0 && !canUp -> 0
                            steps > 0 && !canDown -> 0
                            else -> steps.coerceIn(-1, 1)
                        }
                        if (allowed != 0) {
                            move(allowed)
                            offset -= allowed * rowPx
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Glyph(R.drawable.ic_drag_handle, Colors.muted) }
        Column(Modifier.weight(1f).padding(start = 4.dp, top = 6.dp, bottom = 6.dp)) {
            // A name wraps as far as it needs: a long one ("Resize terminal with keyboard") with large
            // text on a phone takes four lines beside the row's three buttons, and none may be cut off.
            Text(name, color = Colors.ink, fontSize = TextStyles.body)
            if (supporting != null) {
                Text(supporting, color = Colors.muted, fontSize = TextStyles.label, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        }
        StepButton(R.drawable.ic_arrow_up, stringResource(R.string.arrange_move_up, name), enabled = !first) { onMove(-1) }
        StepButton(R.drawable.ic_arrow_down, stringResource(R.string.arrange_move_down, name), enabled = !last) { onMove(1) }
        if (removable) {
            val label = stringResource(R.string.arrange_remove, name)
            Box(
                Modifier.size(TOUCH).clickable(role = Role.Button, onClick = onRemove).semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { Glyph(R.drawable.ic_remove_circle, Colors.muted) }
        } else {
            // The keyboard key stays: without it a keyboard put away has no way back. The lock says so
            // when tapped, as the row's own line does.
            WhyNot(
                description = stringResource(R.string.arrange_cannot_remove, name, stringResource(R.string.arrange_always)),
                reason = stringResource(R.string.arrange_always),
            )
        }
    }
}

/**
 * A control that cannot act, and says why: a lock in the place of the control, whose tap or long
 * press shows [reason] in a tooltip, and which TalkBack reads as [description] - the platform's way
 * to explain a disabled control rather than leave a tap doing nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhyNot(description: String, reason: String) {
    val state = rememberTooltipState()
    val scope = rememberCoroutineScope()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(reason) } },
        state = state,
    ) {
        Box(
            Modifier.size(TOUCH)
                .clickable(role = Role.Button) { scope.launch { state.show() } }
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) { Glyph(R.drawable.ic_lock, Colors.muted, size = 20.dp) }
    }
}

/** A row whose action is not available now, with the reason under its label, and read as disabled. */
@Composable
private fun UnavailableItem(label: String, icon: Int, reason: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics(mergeDescendants = true) { disabled() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, Colors.line, size = 24.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = Colors.muted, fontSize = TextStyles.body)
            Text(reason, color = Colors.muted, fontSize = TextStyles.label)
        }
    }
}

@Composable
private fun StepButton(icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(TOUCH)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, if (enabled) Colors.muted else Colors.line) }
}

/**
 * A group's name, typed on a page of the sheet rather than in a dialog over it: a dialog would take
 * the keyboard from the sheet's window and lose it as the sheet goes. Save is its last row.
 */
@Composable
private fun SheetScope.NamePage(initial: String, onName: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val clean = KeyArrangement.cleanName(text)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Field(stringResource(R.string.field_name), text, autoFocus = true) { text = it.take(KeyArrangement.MAX_NAME + 4) }
        Text(
            stringResource(R.string.arrange_name_hint, KeyArrangement.MAX_NAME),
            color = Colors.muted,
            fontSize = TextStyles.label,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
    Group {
        if (clean != null) {
            SheetItem(stringResource(R.string.action_save), Colors.accent, icon = R.drawable.ic_check, keepOpen = true) { onName(clean) }
        } else {
            UnavailableItem(stringResource(R.string.action_save), R.drawable.ic_check, stringResource(R.string.arrange_name_needed))
        }
    }
}

@Composable
private fun ConfirmDialog(title: String, body: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Colors.surface,
        title = { Text(title, color = Colors.ink) },
        text = { Text(body, color = Colors.muted) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(action, color = Colors.danger) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = Colors.muted) } },
    )
}

/** "25 keys · on the key bar", or why its key is not drawn. */
@Composable
private fun groupSummary(group: KeyGroup, onBar: Boolean): String = when {
    group.shown.isEmpty() -> stringResource(R.string.arrange_group_summary_empty)
    else -> stringResource(
        if (onBar) R.string.arrange_group_summary_on else R.string.arrange_group_summary_off,
        pluralStringResource(R.plurals.arrange_keys, group.shown.size, group.shown.size),
    )
}

@Composable
private fun kindName(kind: KeyKind): String = stringResource(
    when (kind) {
        KeyKind.Bar -> R.string.arrange_kind_bar
        KeyKind.Group -> R.string.arrange_group_groups
        KeyKind.Screen -> R.string.arrange_kind_screen
        KeyKind.Desk -> R.string.arrange_kind_desk
        KeyKind.Arrow -> R.string.arrange_kind_arrows
        KeyKind.Control -> R.string.arrange_kind_control
        KeyKind.Symbol -> R.string.arrange_kind_symbols
        KeyKind.LetterOrDigit -> R.string.arrange_kind_letters
    },
)

/** What a key shows in a chip: its face on the bar, or its name where the bar shows a mark. */
@Composable
internal fun keyFace(key: BarKey, arrangement: KeyArrangement? = null): String = when (key) {
    is BarKey.Desk -> deskLabel(key.key)
    is BarKey.Arrow -> stringResource(arrowFace(key.code).second)
    is BarKey.Chord -> chordLabel(key.letter)
    is BarKey.Typed -> typedFace(key.char)
    BarKey.Slash -> "/"
    else -> keyName(key, arrangement)
}

/** A key's name in the lists, and what TalkBack calls it there. */
@Composable
internal fun keyName(key: BarKey, arrangement: KeyArrangement? = null): String = when (key) {
    BarKey.Escape -> stringResource(R.string.key_escape)
    BarKey.CtrlC -> stringResource(R.string.key_ctrl_c)
    BarKey.Tab -> stringResource(R.string.key_tab)
    BarKey.Enter -> stringResource(R.string.action_enter)
    BarKey.Ctrl -> stringResource(R.string.key_ctrl)
    BarKey.Shift -> stringResource(R.string.key_shift)
    BarKey.Alt -> stringResource(R.string.key_alt)
    BarKey.Paste -> stringResource(R.string.key_paste)
    BarKey.Attach -> stringResource(R.string.upload_attach)
    BarKey.Slash -> stringResource(R.string.arrange_slash)
    BarKey.CommandPalette -> stringResource(R.string.command_palette)
    BarKey.ComposeInput -> stringResource(R.string.compose_toggle)
    BarKey.Arrows -> stringResource(R.string.key_arrows)
    BarKey.Keyboard -> stringResource(R.string.key_keyboard)
    BarKey.ResizeOnKeyboard -> stringResource(R.string.arrange_resize)
    BarKey.InsertPath -> stringResource(R.string.insert_path)
    BarKey.FullScreen -> stringResource(R.string.action_full_screen)
    // Never listed, never offered: the name is only here to keep the `when` whole.
    is BarKey.Unknown -> key.name
    is BarKey.Group -> arrangement?.group(key.id)?.name ?: key.id
    is BarKey.Desk -> deskLabel(key.key)
    is BarKey.Arrow -> stringResource(
        when (key.code) {
            "arrow_up" -> R.string.arrange_arrow_up
            "arrow_down" -> R.string.arrange_arrow_down
            "arrow_left" -> R.string.arrange_arrow_left
            else -> R.string.arrange_arrow_right
        },
    )
    is BarKey.Chord -> chordLabel(key.letter)
    is BarKey.Typed -> if (key.char == ' ') stringResource(R.string.key_space) else key.char.toString()
}

private val ROW_HEIGHT = 56.dp

/**
 * A row's handle, up, down and remove: the platform's 48 dp touch target each. It also puts the
 * handle's mark on the same 16 dp keyline as the icons of the Add keys row under the list.
 */
private val TOUCH = 48.dp
