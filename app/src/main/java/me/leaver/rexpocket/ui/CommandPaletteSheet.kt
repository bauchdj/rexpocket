package me.leaver.rexpocket.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.PaletteEntry
import me.leaver.rexpocket.core.rankPalette

internal data class PaletteCommand(
    val group: String,
    val label: String,
    val subtitle: String? = null,
    val detail: String? = null,
    @DrawableRes val icon: Int,
    val danger: Boolean = false,
    val keywords: String = "",
    val onRun: () -> Unit,
) {
    /** What the selection follows while the list is rebuilt; the lambda is new on every rebuild. */
    val key: Pair<String, String> get() = group to label
}

/**
 * The index of the selected row. The selection follows the command it was made on, since the
 * commands come from live sessions and tabs and a row can move or go away while the palette is
 * open; with nothing selected, or the selected command gone, it falls back to the first row.
 */
internal fun <K> selectedIndex(keys: List<K>, selected: K?): Int = keys.indexOf(selected).coerceAtLeast(0)

/** The key of the row [by] rows from the selected one, kept within the list; null for an empty list. */
internal fun <K> moveSelection(keys: List<K>, selected: K?, by: Int): K? =
    keys.getOrNull((selectedIndex(keys, selected) + by).coerceIn(0, maxOf(keys.lastIndex, 0)))

/**
 * [keys] made unique: each with how many equal keys come before it. Two tabs can have the same
 * title, and the selection must be able to stop on either of them.
 */
internal fun <K> distinctKeys(keys: List<K>): List<Pair<K, Int>> {
    val seen = HashMap<K, Int>()
    return keys.map { key ->
        val n = seen[key] ?: 0
        seen[key] = n + 1
        key to n
    }
}

/**
 * Material 3 command palette inspired by Rex iOS: instant search across terminal actions,
 * tabs, panes, and sessions without leaving the active pane. A query ranks the commands, best
 * first; with a keyboard, Up and Down move the selection, Return runs it and Escape closes.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun CommandPaletteSheet(
    commands: List<PaletteCommand>,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var query by remember { mutableStateOf("") }
    var selectedKey by remember(query) { mutableStateOf<Pair<Pair<String, String>, Int>?>(null) }

    fun dismissAndRun(action: () -> Unit) {
        keyboard?.hide()
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            onDismiss()
            action()
        }
    }

    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }

    val searching = query.isNotBlank()
    val entries = remember(commands) {
        commands.map { cmd ->
            PaletteEntry(cmd.label, cmd.group, cmd.detail, cmd, listOfNotNull(cmd.subtitle, cmd.keywords).joinToString(" "))
        }
    }
    // The rows in the order they are shown: the groups in the order they appear, or, for a query,
    // best match first.
    val shown = remember(commands, entries, query) {
        if (searching) rankPalette(entries, query).map { it.value } else commands.groupBy { it.group }.values.flatten()
    }
    val sections = remember(shown, searching) { if (searching) listOf(shown) else shown.groupBy { it.group }.values.toList() }
    val keys = distinctKeys(shown.map { it.key })
    val selected = selectedIndex(keys, selectedKey)

    ModalBottomSheet(
        onDismissRequest = {
            keyboard?.hide()
            onDismiss()
        },
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        containerColor = Colors.bg,
        contentColor = Colors.ink,
        scrimColor = Colors.scrim,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .size(width = 36.dp, height = 5.dp)
                    .clip(CircleShape)
                    .background(Colors.line),
            )
        },
    ) { AppTextScale {
        SystemBarAppearance(Colors.isDark)
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp),
        ) {
            // Search field pill matching Material 3 Settings search style
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Colors.surface)
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(R.drawable.ic_search, Colors.muted, size = 20.dp)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            stringResource(R.string.command_palette_search),
                            color = Colors.muted,
                            fontSize = TextStyles.body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Colors.ink, fontSize = TextStyles.body),
                        cursorBrush = SolidColor(Colors.accent),
                        modifier = Modifier.fillMaxWidth().testTag(PALETTE_FIELD_TAG).focusRequester(focus).onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionDown -> {
                                    selectedKey = moveSelection(keys, selectedKey, 1)
                                    true
                                }
                                Key.DirectionUp -> {
                                    selectedKey = moveSelection(keys, selectedKey, -1)
                                    true
                                }
                                Key.Enter, Key.NumPadEnter -> {
                                    shown.getOrNull(selected)?.let { dismissAndRun(it.onRun) }
                                    true
                                }
                                Key.Escape -> {
                                    dismissAndRun {}
                                    true
                                }
                                else -> false
                            }
                        },
                    )
                }
                if (query.isNotEmpty()) {
                    RoundButton(
                        R.drawable.ic_close,
                        stringResource(R.string.action_clear),
                        { query = "" },
                        tint = Colors.muted,
                        size = 36.dp,
                        iconSize = 18.dp,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (shown.isEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            stringResource(R.string.search_none),
                            color = Colors.muted,
                            fontSize = TextStyles.subhead,
                        )
                    }
                } else {
                    sections.forEach { items ->
                        if (!searching) {
                            Text(
                                items.first().group,
                                color = Colors.muted,
                                fontSize = TextStyles.label,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp),
                            )
                        }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.card))
                                .background(Colors.surface),
                        ) {
                            items.forEachIndexed { index, cmd ->
                                if (index > 0) {
                                    Box(
                                        Modifier
                                            .padding(start = 56.dp)
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(Colors.line),
                                    )
                                }
                                PaletteRow(cmd, selected = cmd === shown.getOrNull(selected), showGroup = searching) { dismissAndRun(cmd.onRun) }
                            }
                        }
                    }
                }
            }
        }
    } }
}

/** The palette's search field and each of its rows, for the screen tests. */
internal const val PALETTE_FIELD_TAG = "palette-field"
internal const val PALETTE_ROW_TAG = "palette-row"

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PaletteRow(cmd: PaletteCommand, selected: Boolean, showGroup: Boolean, onClick: () -> Unit) {
    val ink = if (cmd.danger) Colors.danger else Colors.ink
    val iconTint = if (cmd.danger) Colors.danger else Colors.muted
    val into = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) into.bringIntoView() }
    // A ranked list mixes the groups, so each row says its own.
    val trailing = listOfNotNull(cmd.group.takeIf { showGroup }, cmd.detail?.takeIf { it.isNotBlank() }).joinToString(" · ")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .bringIntoViewRequester(into)
            .background(if (selected) Colors.keyOn else Color.Transparent)
            .testTag(PALETTE_ROW_TAG)
            .semantics { this.selected = selected }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(cmd.icon, iconTint, size = 22.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                cmd.label,
                color = ink,
                fontSize = TextStyles.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!cmd.subtitle.isNullOrBlank()) {
                Text(
                    cmd.subtitle,
                    color = Colors.muted,
                    fontSize = TextStyles.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing.isNotEmpty()) {
            Spacer(Modifier.width(12.dp))
            Text(
                trailing,
                color = Colors.muted,
                fontSize = TextStyles.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 168.dp),
            )
        }
    }
}
