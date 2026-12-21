package me.leaver.rexpocket.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.terminal.TerminalLink
import me.leaver.rexpocket.R
import me.leaver.rexpocket.ui.guide.GuideLayer
import kotlinx.coroutines.launch

// Bottom sheets: the session switcher and the grouped action menus.

/**
 * Every session on this Rex, nothing more. Picking one opens it on the pane the phone showed
 * there last time; the tab bar and pane strip take over from there.
 */
@Composable
internal fun SessionSheet(
    state: PocketState,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    onCreate: () -> Unit,
) {
    ActionSheet(onDismiss = onDismiss, title = stringResource(R.string.sessions)) {
        Group(icons = false) {
            state.sessions.forEach { session ->
                val active = session.id == state.activeSessionId
                val tabs = state.views[session.id]?.windows?.size
                SheetItem(
                    label = session.label,
                    detail = tabs?.let { pluralStringResource(R.plurals.session_window_count, it, it) },
                    enabled = state.phase == Phase.Live,
                    marked = active,
                ) { onOpen(session.id) }
            }
        }
        Group { SheetItem(stringResource(R.string.session_new), Colors.accent, icon = R.drawable.ic_add, onClick = onCreate) }
    }
}

/**
 * A link or document path long-pressed in the pane: web URLs can be opened in the browser, shared,
 * or opened in Leaf; local document paths can be opened in Leaf (when available on the Rex server)
 * or copied.
 */
@Composable
internal fun LinkSheet(
    link: TerminalLink,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onOpenInLeaf: (() -> Unit)? = null,
) {
    ActionSheet(onDismiss = onDismiss, title = link.text) {
        Group {
            when (link) {
                is TerminalLink.File -> {
                    if (onOpenInLeaf != null) {
                        SheetItem(stringResource(R.string.link_open_in_leaf), Colors.accent, icon = R.drawable.ic_bolt, onClick = onOpenInLeaf)
                    }
                    SheetItem(stringResource(R.string.link_copy), icon = R.drawable.ic_copy, onClick = onCopy)
                }
                is TerminalLink.Web -> {
                    SheetItem(stringResource(R.string.link_open), Colors.accent, icon = R.drawable.ic_open_in_new, onClick = onOpen)
                    if (onOpenInLeaf != null) {
                        SheetItem(stringResource(R.string.link_open_in_leaf), icon = R.drawable.ic_bolt, onClick = onOpenInLeaf)
                    }
                    SheetItem(stringResource(R.string.link_copy), icon = R.drawable.ic_copy, onClick = onCopy)
                    SheetItem(stringResource(R.string.link_share), icon = R.drawable.ic_share, onClick = onShare)
                }
            }
        }
    }
}

/**
 * Lets a sheet row close its sheet. The row's action runs once the sheet has gone: a dialog it opens
 * would otherwise ask for the keyboard while the sheet's window still holds it, and lose it when that
 * window is removed.
 */
internal class SheetScope(val close: (() -> Unit) -> Unit)

/** The content of an open sheet, for the screen tests. */
internal const val ACTION_SHEET_TAG = "action-sheet"

/**
 * A bottom sheet in the app's colours: rows grouped on cards over the dark background, the same
 * look as the host and session lists.
 *
 * Back goes up one step: to the sheet's previous page while [onBack] is given (a sheet with pages
 * passes it while one is open), else the sheet closes. The sheet is a window of its own, so Back
 * reaches only handlers composed inside it: one under the screen that opened the sheet never hears
 * it, and the sheet's own dismiss on Back would close every page at once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActionSheet(
    onDismiss: () -> Unit,
    title: String? = null,
    onBack: (() -> Unit)? = null,
    content: @Composable SheetScope.() -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val rows = SheetScope { action ->
        scope.launch { state.hide() }.invokeOnCompletion {
            onDismiss()
            action()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        containerColor = Colors.bg,
        contentColor = Colors.ink,
        scrimColor = Colors.scrim,
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 4.dp).size(width = 36.dp, height = 5.dp).clip(CircleShape).background(Colors.line))
        },
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
    ) { AppTextScale {
        // Composed first, so a handler of the content's (a page's own, Help's spotlight) is asked first.
        BackHandler { onBack?.invoke() ?: rows.close {} }
        // A modal sheet owns a window with its own status and navigation bar icons.
        SystemBarAppearance(Colors.isDark)
        // A sheet is a window of its own: Help's spotlight for a control in it is drawn here.
        GuideLayer {
            Column(
                Modifier.fillMaxWidth().testTag(ACTION_SHEET_TAG).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp),
            ) {
                if (title != null) {
                    Text(
                        title,
                        color = Colors.ink,
                        fontSize = TextStyles.title,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    )
                }
                rows.content()
            }
        }
    } }
}

/**
 * A card of rows, with an optional caption above it. The rows are separated by hairlines inset to
 * where their text starts, as the platform's grouped lists are: past the icon slot when the rows
 * have icons, at the margin when they do not.
 */
@Composable
internal fun SheetScope.Group(
    label: String? = null,
    icons: Boolean = true,
    iconWidth: Dp = 24.dp,
    content: @Composable SheetScope.() -> Unit,
) {
    if (label != null) {
        Text(
            label,
            color = Colors.muted,
            fontSize = TextStyles.label,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 8.dp),
        )
    } else {
        Spacer(Modifier.height(12.dp))
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(Colors.surface)) {
        val inset = if (icons) 32.dp + iconWidth else 16.dp
        GroupRows(this@Group, inset, content)
    }
}

/**
 * Lays the rows of a group out with a hairline between each pair. A plain layout of the rows as
 * they are composed: a row that moves (Arrange keys' rows, by key) moves on screen at once. It was a
 * SubcomposeLayout before, which recomposed a moved row in its slot without measuring the group
 * again, so the list kept its old order on screen while the setting changed underneath.
 */
@Composable
private fun GroupRows(scope: SheetScope, inset: Dp, content: @Composable SheetScope.() -> Unit) {
    // Where each hairline goes, from the last layout; drawn behind the rows, in the gaps between them.
    var lines by remember { mutableStateOf(IntArray(0)) }
    val color = Colors.line
    Layout(
        content = { scope.content() },
        modifier = Modifier.drawBehind {
            val start = inset.toPx()
            val thickness = 1.dp.toPx()
            val (from, to) = if (layoutDirection == LayoutDirection.Rtl) 0f to size.width - start else start to size.width
            for (y in lines) drawRect(color, topLeft = Offset(from, y.toFloat()), size = Size(to - from, thickness))
        },
    ) { measurables, constraints ->
        val rows = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val line = 1.dp.roundToPx()
        val height = rows.sumOf { it.height } + line * (rows.size - 1).coerceAtLeast(0)
        layout(constraints.maxWidth, height) {
            val at = IntArray((rows.size - 1).coerceAtLeast(0))
            var y = 0
            rows.forEachIndexed { i, row ->
                if (i > 0) {
                    at[i - 1] = y
                    y += line
                }
                row.place(0, y)
                y += row.height
            }
            if (!at.contentEquals(lines)) lines = at
        }
    }
}

/** The most a row's detail takes beside its label, so a long one wraps rather than crowding it out. */
private val DETAIL_MAX = 152.dp

/** The chevron that ends a row which [opens][SheetItem] another page or dialog, for the screen tests. */
internal const val ROW_CHEVRON_TAG = "sheet-row-chevron"

/**
 * One row of a sheet: an optional leading icon, the label, a detail or a check at the end. The row is
 * at least 56 dp high, the platform's one-line list item, and grows as its text wraps: a label takes
 * up to three lines and a detail two, so neither is cut off on a narrow phone or with large text.
 * The detail keeps to the end, at most [DETAIL_MAX] wide, so the label always has the most room;
 * once it would wrap, or the label would have to break a word beside it, the detail goes under the
 * label instead. A label with [keepPathEnd] stays on one line and keeps the path's end in view. A
 * group's rows either all have icons or none do, so their labels share one keyline.
 *
 * A row that only changes what its own detail shows - a switch, a pick between two - stays open
 * ([keepOpen]): closing the sheet would take away the one place the change is visible. A
 * [supporting] line says more under the label, in up to four lines.
 *
 * A row that [opens] another page or dialog - Terminal controls, Arrange keys, the two times - ends in
 * a chevron, as "Double-tap time ›"; a row that steps through values or acts at once has none.
 */
@Composable
internal fun SheetScope.SheetItem(
    label: String,
    color: Color = Colors.ink,
    detail: String? = null,
    marked: Boolean = false,
    icon: Int? = null,
    enabled: Boolean = true,
    keepOpen: Boolean = false,
    keepPathEnd: Boolean = false,
    /** A line under the label, for what the row leads to or why it is as it is. */
    supporting: String? = null,
    leading: (@Composable () -> Unit)? = null,
    /** Whether the row opens another page or dialog, and so ends in a chevron. */
    opens: Boolean = false,
    /** For a modifier that marks the row, such as Help's guideTarget. */
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val weight = if (marked) FontWeight.SemiBold else FontWeight.Normal
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Beside the label while both fit there; under it once the detail would wrap or the label would
        // have to break a word to make room for it, as large text on a narrow phone makes them.
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val stacked = detail != null && with(density) {
            val trailing = (if (marked) 32.dp else 0.dp) + (if (opens) 28.dp else 0.dp)
            val room = maxWidth - 32.dp - (if (leading != null || icon != null) 40.dp else 0.dp) - trailing
            val detailWidth = measurer.measure(detail, TextStyle(fontSize = TextStyles.label), maxLines = 1).size.width.toDp()
            val labelRoom = room - 12.dp - detailWidth
            val labelStyle = TextStyle(fontSize = TextStyles.body, fontWeight = weight)
            val widestWord = label.split(' ').maxOf { word -> measurer.measure(word, labelStyle, maxLines = 1).size.width }.toDp()
            detailWidth > minOf(DETAIL_MAX, room / 2) || widestWord > labelRoom ||
                measurer.measure(label, labelStyle, constraints = Constraints(maxWidth = labelRoom.roundToPx().coerceAtLeast(1))).lineCount > 3
        }
        Row(
            modifier.fillMaxWidth().heightIn(min = 56.dp)
                .alpha(if (enabled) 1f else 0.6f)
                .clickable(enabled = enabled) { if (keepOpen) onClick() else close(onClick) }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
            } else if (icon != null) {
                Glyph(icon, if (color == Colors.ink) Colors.muted else color, size = 24.dp)
            }
            if (leading != null || icon != null) Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                if (keepPathEnd) {
                    SingleLineLabel(label, color = color, fontWeight = weight, keepPathEnd = true)
                } else {
                    Text(
                        label,
                        color = color,
                        fontSize = TextStyles.body,
                        fontWeight = weight,
                        maxLines = if (stacked) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (supporting != null) {
                    Text(supporting, color = Colors.muted, fontSize = TextStyles.label, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                if (stacked && detail != null) {
                    Text(detail, color = Colors.muted, fontSize = TextStyles.label)
                }
            }
            if (detail != null && !stacked) {
                Spacer(Modifier.width(12.dp))
                Text(
                    detail,
                    color = Colors.muted,
                    fontSize = TextStyles.label,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = DETAIL_MAX),
                )
            }
            if (marked) {
                Spacer(Modifier.width(12.dp))
                Glyph(R.drawable.ic_check, Colors.accent, size = 20.dp)
            }
            if (opens) {
                Spacer(Modifier.width(8.dp))
                Glyph(R.drawable.ic_chevron_right, Colors.muted, Modifier.testTag(ROW_CHEVRON_TAG), size = 20.dp)
            }
        }
    }
}

/**
 * Move up and Move down, on a card under a caption that says where the row is now ("2 of 7"). They
 * keep the sheet open, so a row can be moved several places in a row, and stay in place greyed out
 * at the ends so the buttons do not jump under the finger. [index] is the row's place in its whole
 * order, whatever a filter or the search shows; [why] greys both out and says why.
 */
@Composable
internal fun SheetScope.MoveRows(index: Int, count: Int, why: String? = null, onMove: (to: Int) -> Unit) {
    if (index < 0 || count < 2) return
    Group(stringResource(R.string.order_place, index + 1, count)) {
        SheetItem(
            stringResource(R.string.action_move_up),
            icon = R.drawable.ic_arrow_up,
            detail = why,
            enabled = why == null && index > 0,
            keepOpen = true,
        ) { onMove(index - 1) }
        SheetItem(
            stringResource(R.string.action_move_down),
            icon = R.drawable.ic_arrow_down,
            detail = why,
            enabled = why == null && index < count - 1,
            keepOpen = true,
        ) { onMove(index + 1) }
    }
}
