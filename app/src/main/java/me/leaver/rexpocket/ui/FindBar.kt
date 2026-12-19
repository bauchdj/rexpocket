package me.leaver.rexpocket.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.MAX_MATCHES
import me.leaver.rexpocket.core.SearchMatch
import me.leaver.rexpocket.core.nextCurrent
import me.leaver.rexpocket.core.searchScrollback
import me.leaver.rexpocket.terminal.TerminalSession

// Find in the pane's scrollback: a bar over the pane with the query, the count, the way to the next
// and previous match and the case switch. The pane's own terminal is searched - the screen and every
// row of history it holds, which is what Rex's snapshot gave it and all the output since - and the
// matches are drawn on the pane.

/**
 * What Find has: the query, the case switch, the matches (rows from [firstRow] of the scrollback)
 * and the one it is on. The terminal it searches is given to [search], so a test can give it rows.
 */
@Stable
internal class FindModel {
    var query by mutableStateOf(TextFieldValue(""))
    var caseSensitive by mutableStateOf(false)
    var matches by mutableStateOf<List<SearchMatch>>(emptyList())
        private set
    var current by mutableIntStateOf(-1)
        private set
    var firstRow by mutableIntStateOf(0)
        private set

    /** True once a search has run for the query as it is: before that, no count is shown. */
    var searched by mutableStateOf(false)
        private set

    /** True while the pane's scrollback is still being restored: Find waits for it before it searches. */
    var loading by mutableStateOf(false)

    /** A row of the scrollback, counted from its oldest, of the match Find is on; null with none. */
    val currentRow: Int? get() = matches.getOrNull(current)?.let { it.row + firstRow }

    /** Searches [scrollback] again, keeping the match Find was on where it can. */
    fun take(scrollback: TerminalSession.Scrollback?) {
        val text = query.text
        if (scrollback == null || text.isEmpty()) {
            matches = emptyList()
            current = -1
            searched = text.isNotEmpty()
            return
        }
        val before = matches.getOrNull(current)?.let { it.copy(row = it.row + firstRow - scrollback.firstRow, endRow = it.endRow + firstRow - scrollback.firstRow) }
        val found = searchScrollback(scrollback.rows, text, caseSensitive)
        firstRow = scrollback.firstRow
        matches = found
        current = nextCurrent(found, before)
        searched = true
    }

    /** The query changed: start again from the newest match. */
    fun restart() {
        matches = emptyList()
        current = -1
        searched = false
        loading = false
    }

    /** Steps to the next match (towards newer output), or the previous, round the ends. */
    fun step(forward: Boolean) {
        if (matches.isEmpty()) return
        current = if (forward) (current + 1) % matches.size else (current - 1 + matches.size) % matches.size
    }

    /** "3 of 12", "No matches", "Loading history…", or nothing before a search. */
    @Composable
    fun countText(): String? = when {
        loading -> stringResource(R.string.find_loading)
        !searched -> null
        matches.isEmpty() -> stringResource(R.string.find_none)
        matches.size >= MAX_MATCHES -> stringResource(R.string.find_count_many, current + 1, matches.size)
        else -> stringResource(R.string.find_count, current + 1, matches.size)
    }
}

/**
 * Keeps [model] searching [session] while Find is open: again a moment after the query or the case
 * switch changes (scrolling to the match), and while the terminal's content changes - the
 * program's output, or a resize that reflows it - at most as often as [FIND_OUTPUT_MS] (staying
 * where the person is). The matches are drawn on the pane, and the pane scrolls to the one Find is
 * on whenever that changes. A pane's scrollback is restored behind its screen, so a search waits
 * until that is in rather than miss most of what it holds.
 */
@Composable
internal fun FindEffects(model: FindModel, open: Boolean, session: TerminalSession?) {
    LaunchedEffect(open, session) {
        if (!open || session == null) {
            session?.highlights = null
            return@LaunchedEffect
        }
        val changes = Channel<Unit>(Channel.CONFLATED)
        session.onContentChanged = { changes.trySend(Unit) }
        suspend fun searchNow() {
            if (model.query.text.isEmpty()) {
                model.take(null)
                return
            }
            while (withContext(Dispatchers.Default) { session.historyPending }) {
                model.loading = true
                delay(FIND_HISTORY_MS)
            }
            model.loading = false
            val rows = withContext(Dispatchers.Default) { runCatching { session.scrollbackRows() }.getOrNull() }
            model.take(rows)
        }
        try {
            coroutineScope {
                launch {
                    snapshotFlow { model.query.text to model.caseSensitive }.collectLatest {
                        model.restart()
                        delay(FIND_TYPING_MS)
                        searchNow()
                    }
                }
                launch {
                    changes.refreshAtMostEvery(FIND_OUTPUT_MS) {
                        if (model.query.text.isNotEmpty()) searchNow()
                    }
                }
                launch {
                    snapshotFlow { Triple(model.matches, model.current, model.firstRow) }.collectLatest { (matches, current, first) ->
                        session.highlights = TerminalSession.Highlights(matches, current, first)
                    }
                }
                launch {
                    // Only a new place to be moves the pane, not output that leaves the match where it is.
                    snapshotFlow { model.currentRow }.collectLatest { row -> if (row != null) session.scrollToRow(row) }
                }
            }
        } finally {
            session.onContentChanged = null
            session.highlights = null
        }
    }
}

/**
 * Runs [refresh] for the changes that arrive on this channel: a moment after the first, then again
 * for whatever came while it waited or ran, so that output that never rests for [intervalMs] is
 * still searched about that often, and once more after it stops. Changes that come within one wait
 * make one refresh.
 */
internal suspend fun ReceiveChannel<Unit>.refreshAtMostEvery(intervalMs: Long, refresh: suspend () -> Unit) {
    consumeEach {
        delay(intervalMs)
        tryReceive() // What came during the wait is in what the refresh reads.
        refresh()
    }
}

/**
 * How long typing rests before Find searches; how long output waits between searches, which comes
 * in bursts; and how often a search that is waiting for the scrollback to be restored looks again.
 */
private const val FIND_TYPING_MS = 150L
private const val FIND_OUTPUT_MS = 400L
private const val FIND_HISTORY_MS = 200L

/** The bar's width from which the count goes beside the query rather than under it. */
private val FIND_BESIDE_MIN_WIDTH = 560.dp

internal const val FIND_FIELD_TAG = "find-field"
internal const val FIND_BAR_TAG = "find-bar"

/** The count, on one line, cut short with an ellipsis where it has no more room. */
@Composable
private fun FindCount(text: String, none: Boolean, modifier: Modifier = Modifier) {
    Text(
        text,
        color = if (none) Colors.muted else Colors.ink,
        fontSize = TextStyles.label,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * The bar: the query, focused as it opens; the count, which TalkBack reads as it changes; the case
 * switch; previous and next; close. Return goes to the next match and Shift+Return to the previous
 * (F3 and Shift+F3 too), Escape closes, and the screen's other shortcuts still work from the field
 * ([onShortcut]).
 */
@Composable
internal fun FindBar(
    model: FindModel,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onShortcut: (android.view.KeyEvent) -> Boolean = { false },
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        // Whatever was in it is selected, so typing replaces it.
        model.query = model.query.copy(selection = TextRange(0, model.query.text.length))
        runCatching { focus.requestFocus() }
    }
    BoxWithConstraints(modifier) {
        // Beside the query, the count would take what the buttons leave of it on a phone, or with large
        // text: there it goes under the query, which keeps the rest of the bar's width.
        val stacked = maxWidth < FIND_BESIDE_MIN_WIDTH
        val count = model.countText()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).heightIn(min = 48.dp)
                .floating(RoundedCornerShape(24.dp)).testTag(FIND_BAR_TAG),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(12.dp))
            Glyph(R.drawable.ic_search, Colors.muted, size = 20.dp)
            Spacer(Modifier.width(8.dp))
            val hint = stringResource(R.string.find_hint)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Box(contentAlignment = Alignment.CenterStart) {
                    if (model.query.text.isEmpty()) {
                        Text(hint, color = Colors.muted, fontSize = TextStyles.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BasicTextField(
                        value = model.query,
                        onValueChange = { model.query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Colors.ink, fontSize = TextStyles.body),
                        cursorBrush = SolidColor(Colors.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                        keyboardActions = KeyboardActions(onSearch = { model.step(forward = true) }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(FIND_FIELD_TAG)
                            .semantics { contentDescription = hint }
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (event.key) {
                                    Key.Enter, Key.NumPadEnter, Key.F3 -> {
                                        model.step(forward = !event.isShiftPressed)
                                        true
                                    }
                                    Key.Escape -> {
                                        onClose()
                                        true
                                    }
                                    else -> onShortcut(event.nativeKeyEvent)
                                }
                            },
                    )
                }
                if (stacked) count?.let { FindCount(it, model.matches.isEmpty(), Modifier.fillMaxWidth()) }
            }
            if (!stacked) {
                count?.let {
                    Spacer(Modifier.width(8.dp))
                    FindCount(it, model.matches.isEmpty(), Modifier.widthIn(max = 120.dp))
                }
            }
            val case = stringResource(R.string.find_case)
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(24.dp))
                    .toggleable(value = model.caseSensitive, role = Role.Switch) { model.caseSensitive = it }
                    .semantics { contentDescription = case },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Aa",
                    color = if (model.caseSensitive) Colors.onAccent else Colors.muted,
                    fontSize = TextStyles.label,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                        .background(if (model.caseSensitive) Colors.accent else Colors.key)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            RoundButton(R.drawable.ic_arrow_up, stringResource(R.string.find_previous), { model.step(forward = false) }, tint = Colors.muted, size = 48.dp, enabled = model.matches.isNotEmpty())
            RoundButton(R.drawable.ic_arrow_down, stringResource(R.string.find_next), { model.step(forward = true) }, tint = Colors.muted, size = 48.dp, enabled = model.matches.isNotEmpty())
            RoundButton(R.drawable.ic_close, stringResource(R.string.find_close), onClose, tint = Colors.muted, size = 48.dp)
        }
    }
}
