package me.leaver.rexpocket.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.DeskKey
import me.leaver.rexpocket.core.KeyPress
import me.leaver.rexpocket.core.symbolPress

/** Where a pinned pad goes: centred over its key, and kept off the screen's edge, where the system's back gesture lives. */
internal fun popupAbove(edge: Int) = object : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2)
            .coerceIn(edge, maxOf(edge, windowSize.width - popupContentSize.width - edge))
        val y = (anchorBounds.top - popupContentSize.height - anchorBounds.height / 3).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}

/**
 * Fn: a tap pins the panel of the keys a phone keyboard lacks above the bar, and a second tap puts
 * it away. The panel is not focusable, so the phone keyboard stays up under it, and the bar's
 * modifiers can still be tapped while it is open: Shift then End selects, Ctrl then F5 is C-F5.
 */
@Composable
internal fun FnKey(modifier: Modifier, onDesk: (DeskKey) -> Unit, onSymbol: (KeyPress) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.key_more)
    val state = stringResource(if (open) R.string.arrows_pinned else R.string.mod_off)
    val edge = with(LocalDensity.current) { POPUP_EDGE.roundToPx() }
    val above = remember(edge) { popupAbove(edge) }
    Box(
        modifier.height(KEY_HEIGHT).clip(RoundedCornerShape(Radius.chip))
            .background(if (open) Colors.keyOn else Colors.clear)
            .clickable(role = Role.Button) { open = !open }
            .semantics { contentDescription = label; stateDescription = state }
            .padding(horizontal = KEY_PAD),
        contentAlignment = Alignment.Center,
    ) {
        KeyText(stringResource(R.string.key_more_short), if (open) Colors.accent else Colors.ink)
        if (open) {
            Popup(popupPositionProvider = above, properties = PopupProperties(focusable = false)) {
                FnPanel(onDesk, onSymbol)
            }
        }
    }
}

/** The panel's rows: the moving and editing keys, the function keys in two sixes, then symbols. */
@Composable
private fun FnPanel(onDesk: (DeskKey) -> Unit, onSymbol: (KeyPress) -> Unit) {
    val panelWidth = fnPanelWidth(LocalConfiguration.current.screenWidthDp.dp)
    val names = mapOf(
        DeskKey.Home to stringResource(R.string.key_home),
        DeskKey.End to stringResource(R.string.key_end),
        DeskKey.PageUp to stringResource(R.string.key_page_up),
        DeskKey.PageDown to stringResource(R.string.key_page_down),
        DeskKey.Insert to stringResource(R.string.key_insert),
        DeskKey.Delete to stringResource(R.string.key_delete),
    )
    val function = DeskKey.entries.filter { it !in names }
    Column(
        Modifier.width(panelWidth).floating(RoundedCornerShape(Radius.card)).padding(PAD_INSET),
        verticalArrangement = Arrangement.spacedBy(CHORD_GAP),
    ) {
        val rows = listOf(names.keys.toList(), function.take(6), function.drop(6)).map { row ->
            row.map { key -> (names[key] ?: key.name) to { onDesk(key) } }
        } + listOf(FN_SYMBOLS.map { (symbol, keyPress) -> symbol.toString() to { onSymbol(keyPress) } })
        for (row in rows) {
            Row(Modifier.fillMaxWidth().height(KEY_HEIGHT), horizontalArrangement = Arrangement.spacedBy(CHORD_GAP)) {
                for ((name, press) in row) {
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(Radius.chip))
                            .background(Colors.key)
                            .clickable(role = Role.Button, onClick = press),
                        contentAlignment = Alignment.Center,
                    ) {
                        KeyText(name, Colors.ink)
                    }
                }
            }
        }
    }
}

/** The pinned pad's maximum width: six keys across, shrunk to stay inside narrow or split-screen windows. */
internal val FN_PANEL_WIDTH = 336.dp

internal fun fnPanelWidth(windowWidth: Dp): Dp =
    minOf(FN_PANEL_WIDTH, (windowWidth - POPUP_EDGE * 2).coerceAtLeast(0.dp))

/** The symbols a phone keyboard buries that a shell line is full of. */
internal val FN_SYMBOLS: List<Pair<Char, KeyPress>> =
    "|~`\\/-_".map { symbol -> symbol to requireNotNull(symbolPress(symbol)) { "Unsupported Fn symbol: $symbol" } }
