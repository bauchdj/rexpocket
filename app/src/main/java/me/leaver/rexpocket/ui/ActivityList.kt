package me.leaver.rexpocket.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.ActivityGroup
import me.leaver.rexpocket.core.ActivityItem
import me.leaver.rexpocket.core.ActivitySection
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.SeenCheck
import me.leaver.rexpocket.core.TabAttention
import me.leaver.rexpocket.core.WindowInfo
import me.leaver.rexpocket.core.activityAge
import me.leaver.rexpocket.core.activityBySession
import me.leaver.rexpocket.core.activitySections
import me.leaver.rexpocket.core.approvalKeys
import me.leaver.rexpocket.core.needsYouSections
import me.leaver.rexpocket.core.runningItems
import me.leaver.rexpocket.core.tabAttention
import me.leaver.rexpocket.data.SavedHost
import me.leaver.rexpocket.ui.guide.GuideSpot
import me.leaver.rexpocket.ui.guide.guideTarget

// The home's filters: Activity - every tab a program reported on, grouped as Rex's Activity groups
// it - Needs you - what waits on the person, and what failed or finished that they have not seen -
// and Running, each a list in Rex's priority order under each connected host's name.

/**
 * Which of the home's lists shows: every host's tree, the Activity view (every tab a program
 * reported on, grouped as Rex's Activity groups it), what needs the person, or what runs.
 */
enum class HomeFilter {
    All, Activity, NeedsYou, Running;

    companion object {
        fun of(name: String?): HomeFilter = entries.firstOrNull { it.name == name } ?: All
    }
}

/**
 * The tabs [filter] lists of one host, most pressing first: for Needs you the waiting ones, and the
 * failed and done ones not yet [seen]; for Running every tab with anything at work, whatever else
 * it has - so a tab can be in both. Seen is per report: a seen done report of a pane that still
 * works leaves it running.
 */
internal fun filterSections(
    state: PocketState,
    filter: HomeFilter,
    seen: SeenCheck,
    prefs: ActivityPrefs = ActivityPrefs(),
): List<ActivitySection> =
    when (filter) {
        HomeFilter.All -> activitySections(state, seen)
        HomeFilter.Activity -> activitySections(state, seen, prefs.idle(seen))
        HomeFilter.NeedsYou -> needsYouSections(state, seen)
        HomeFilter.Running -> runningItems(state, seen).takeIf { it.isNotEmpty() }?.let { listOf(ActivitySection(ActivityGroup.Running, it)) }.orEmpty()
    }

/**
 * The words for what else a tab has besides a report of group [shown], in Rex's order: "running",
 * "1 done", "2 blocked". A row says them after its own state.
 */
@Composable
internal fun alsoWords(attention: TabAttention, shown: ActivityGroup): List<String> = attention.alsoBesides(shown).map { (group, n) ->
    when (group) {
        ActivityGroup.Running -> stringResource(R.string.state_running)
        ActivityGroup.Waiting -> stringResource(R.string.home_count_waiting, n)
        ActivityGroup.Failed -> stringResource(R.string.home_count_failed, n)
        ActivityGroup.Done -> stringResource(R.string.home_count_done, n)
        ActivityGroup.Idle -> stringResource(R.string.state_idle)
    }
}

/**
 * The Activity view's two settings, as Rex's: "Show Activity by Session" (else by priority) and
 * "Include idle processes in activity" - off, an idle tab is listed until it was seen; on, always.
 */
data class ActivityPrefs(val bySession: Boolean = false, val includeIdle: Boolean = false) {
    /** Which idle reports are left out: the seen ones, or none with Include idle. */
    fun idle(seen: SeenCheck): SeenCheck =
        if (includeIdle) { _, _ -> false } else seen
}

/**
 * The Activity view's controls, at the top of its list: By priority or By session, as two chips
 * that say which is on, and Include idle, a switch the whole row toggles. All 48 dp.
 */
@Composable
internal fun ActivityControls(prefs: ActivityPrefs, onPrefs: (ActivityPrefs) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((bySession, label) in listOf(
                false to stringResource(R.string.activity_by_priority),
                true to stringResource(R.string.activity_by_session),
            )) {
                FilterChip(
                    selected = prefs.bySession == bySession,
                    onClick = { onPrefs(prefs.copy(bySession = bySession)) },
                    label = { Text(label, fontSize = TextStyles.label, fontWeight = FontWeight.Medium) },
                    colors = chipColors(),
                    border = null,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.card))
                .toggleable(value = prefs.includeIdle, role = Role.Switch) { onPrefs(prefs.copy(includeIdle = it)) }
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.activity_include_idle), color = Colors.ink, fontSize = TextStyles.label, modifier = Modifier.weight(1f))
            Switch(checked = prefs.includeIdle, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = Colors.accent))
        }
    }
}

@Composable
internal fun chipColors() = FilterChipDefaults.filterChipColors(
    containerColor = Colors.surface,
    labelColor = Colors.ink,
    selectedContainerColor = Colors.keyOn,
    selectedLabelColor = Colors.accent,
)

/** A caption over a group of the Activity view, or a host or a session in it: a TalkBack heading. */
@Composable
private fun ActivityCaption(text: String, color: Color) {
    Text(
        text,
        color = color,
        fontSize = TextStyles.label,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, bottom = 6.dp).semantics { heading() },
    )
}

/** The caption a group is said by, as Rex writes it: Blocked, Failed, Done, Working. */
@Composable
internal fun activityGroupName(group: ActivityGroup): String = stringResource(
    when (group) {
        ActivityGroup.Waiting -> R.string.activity_waiting
        ActivityGroup.Failed -> R.string.activity_failed
        ActivityGroup.Done -> R.string.activity_done
        ActivityGroup.Running -> R.string.activity_running
        ActivityGroup.Idle -> R.string.activity_idle
    },
)

/** A state's colour: amber waiting, red failed, blue done, green running. The word always goes with it. */
internal fun activityTint(group: ActivityGroup): Color = when (group) {
    ActivityGroup.Waiting -> Colors.amber
    ActivityGroup.Failed -> Colors.danger
    ActivityGroup.Done -> Colors.accent
    ActivityGroup.Running -> Colors.ok
    ActivityGroup.Idle -> Colors.muted
}

/** A state as a word on a tinted pill: Blocked, Failed, Done, Working. The word carries it, not only the colour. */
@Composable
internal fun StateChip(group: ActivityGroup, modifier: Modifier = Modifier) {
    val tint = activityTint(group)
    Text(
        activityGroupName(group),
        color = tint,
        fontSize = TextStyles.label,
        fontWeight = FontWeight.Medium,
        modifier = modifier.clip(RoundedCornerShape(50)).background(tint.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** The most pressing state among [tabs] that is news, as the session's chip says it. */
internal fun sessionChip(tabs: List<WindowInfo>, state: PocketState, seen: SeenCheck): ActivityGroup? =
    tabs.mapNotNull { tabAttention(it, state, seen)?.group }.minByOrNull { it.ordinal }

/**
 * The chips over the list: All, Activity, Needs you and Running, each count across every connected
 * host. The chip on is said as selected; its count is in its words, so TalkBack reads it.
 */
@Composable
internal fun FilterChips(
    filter: HomeFilter,
    needsYou: Int,
    running: Int,
    onFilter: (HomeFilter) -> Unit,
    modifier: Modifier = Modifier,
    /** Some hosts are not connected, so the counts are the connected hosts' only: the counted chips carry a hollow mark. */
    partial: Boolean = false,
) {
    val connectedOnly = stringResource(R.string.home_counts_connected_only)
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        for (choice in HomeFilter.entries) {
            val label = when (choice) {
                HomeFilter.All -> stringResource(R.string.filter_all)
                HomeFilter.Activity -> stringResource(R.string.filter_activity)
                HomeFilter.NeedsYou -> stringResource(R.string.filter_needs_you, needsYou)
                HomeFilter.Running -> stringResource(R.string.filter_running, running)
            }
            val marked = partial && choice != HomeFilter.All
            FilterChip(
                selected = filter == choice,
                onClick = { onFilter(choice) },
                label = { Text(label, fontSize = TextStyles.label, fontWeight = FontWeight.Medium) },
                trailingIcon = if (marked) {
                    { Box(Modifier.size(7.dp).border(1.5.dp, Colors.muted, CircleShape)) }
                } else {
                    null
                },
                colors = chipColors(),
                border = null,
                modifier = Modifier.heightIn(min = 48.dp)
                    .guideTarget(
                        when (choice) {
                            HomeFilter.NeedsYou -> GuideSpot.HomeNeedsYou
                            HomeFilter.Activity -> GuideSpot.HomeActivity
                            else -> null
                        },
                    )
                    .semantics { if (marked) stateDescription = connectedOnly },
            )
        }
    }
}

/**
 * How many idle tabs the Activity view leaves out because they were seen, across [states]: the
 * count of "N idle tabs hidden · Show", which turns Include idle on. Zero with Include idle on.
 */
internal fun hiddenIdle(states: List<Pair<PocketState, SeenCheck>>, prefs: ActivityPrefs): Int {
    if (prefs.includeIdle) return 0
    return states.sumOf { (state, seen) ->
        val all = activitySections(state, seen, prefs.copy(includeIdle = true).idle(seen)).sumOf { it.items.size }
        val shown = activitySections(state, seen, prefs.idle(seen)).sumOf { it.items.size }
        (all - shown).coerceAtLeast(0)
    }
}

/** [sections] narrowed by [query] on a tab's title, its session and its message. */
@Composable
internal fun searched(sections: List<ActivitySection>, state: PocketState, query: String): List<ActivitySection> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return sections
    return sections.mapNotNull { section ->
        val items = section.items.filter { item ->
            val title = state.views[item.sessionId]?.let { tabTitle(it, item.window, state).text } ?: item.window.label
            listOfNotNull(title, item.sessionLabel, item.record.msg, item.record.app).any { it.lowercase().contains(q) }
        }
        if (items.isEmpty()) null else section.copy(items = items)
    }
}

/** What a filtered row's buttons and sheet do. */
internal class AttentionOps(
    /** Opens the pane whose program reported. */
    val open: (ActivityItem) -> Unit,
    /** Opens the tab's sheet: a long press, and the row's ⋮. */
    val manage: (ActivityItem) -> Unit,
    /** Marks a done or failed row seen, so it leaves the list (with Undo). */
    val dismiss: (ActivityItem) -> Unit,
    /** Opens the reply to a waiting program; Needs you's and Activity's only. */
    val reply: ((ActivityItem) -> Unit)? = null,
    /** Ctrl+C to the pane of a program at work or waiting; Needs you's and Activity's only. */
    val interrupt: ((ActivityItem) -> Unit)? = null,
    /** Approve (true) or Deny an agent's approval prompt; Needs you's and Activity's only. */
    val answer: ((ActivityItem, Boolean) -> Unit)? = null,
)

/** One connected host of a filtered list: its sections, already narrowed by the search. */
internal class FilteredHost(val host: SavedHost, val state: PocketState, val seen: SeenCheck, val sections: List<ActivitySection>)

/** One row of the Activity view, from any connected host: the row, its host's state and its ops. */
private class HostedItem(val item: ActivityItem, val state: PocketState, val ops: AttentionOps, val host: String?)

/**
 * The filtered list of the home: [hosts] are the connected ones the filter lists. Needs you and
 * Running show each host's rows under its name; Activity by priority is one list across the hosts,
 * group by group, as Rex's Activity, and by session shows each host's sessions. [unheard] are the
 * hosts the filter cannot hear, each with its way in.
 */
internal fun LazyListScope.filteredHome(
    filter: HomeFilter,
    prefs: ActivityPrefs,
    onPrefs: (ActivityPrefs) -> Unit,
    hosts: List<FilteredHost>,
    searching: Boolean,
    unheard: List<SavedHost>,
    connected: (hostId: String) -> Boolean,
    opsFor: (SavedHost) -> AttentionOps,
    onConnect: (SavedHost) -> Unit,
    onRetry: (hostId: String) -> Unit,
) {
    val connectAll: () -> Unit = { unheard.forEach { if (connected(it.id)) onRetry(it.id) else onConnect(it) } }
    var shown = 0
    if (filter == HomeFilter.Activity) {
        item(key = "activity-controls") { ActivityControls(prefs, onPrefs) }
        // Include idle off hides the idle tabs that were seen: say how many, with the way to them.
        val hidden = hiddenIdle(hosts.map { it.state to it.seen }, prefs)
        if (hidden > 0 && !searching) {
            item(key = "activity-idle-hidden") {
                NoteRow(
                    pluralStringResource(R.plurals.activity_idle_hidden, hidden, hidden),
                    stringResource(R.string.action_show) to { onPrefs(prefs.copy(includeIdle = true)) },
                )
            }
        }
    }
    if (filter == HomeFilter.Activity && !prefs.bySession) {
        // A row names its host when more than one is connected.
        val named = hosts.size > 1
        for (group in ActivityGroup.entries) {
            val rows = hosts.flatMap { h ->
                val ops = opsFor(h.host)
                h.sections.filter { it.group == group }.flatMap { it.items }
                    .map { HostedItem(it, h.state, ops, h.host.label.takeIf { named }) }
            }
            if (rows.isEmpty()) continue
            shown++
            item(key = "activity-group-${group.name}") { ActivityCaption("${activityGroupName(group)} · ${rows.size}", activityTint(group)) }
            item(key = "activity-rows-${group.name}") { HostedRows(rows) }
        }
    } else {
        for (h in hosts) {
            if (h.sections.isEmpty()) continue
            shown++
            item(key = "filter-host-${h.host.id}") { ActivityCaption(h.host.label, Colors.ink) }
            val ops = opsFor(h.host)
            if (filter == HomeFilter.Activity) {
                // By session: each session's tabs, in Rex's order of its tabs.
                val inList = h.sections.flatMap { it.items }.mapTo(HashSet()) { it.window.id }
                for (session in activityBySession(h.state, h.seen, prefs.idle(h.seen))) {
                    val rows = session.items.filter { it.window.id in inList }
                    if (rows.isEmpty()) continue
                    item(key = "activity-session-${h.host.id}-${session.sessionId}") { ActivityCaption(session.label, Colors.muted) }
                    item(key = "activity-session-rows-${h.host.id}-${session.sessionId}") {
                        HostedRows(rows.map { HostedItem(it, h.state, ops, null) })
                    }
                }
            } else {
                item(key = "attention-${h.host.id}") { HostedRows(h.sections.flatMap { it.items }.map { HostedItem(it, h.state, ops, null) }) }
            }
        }
    }
    if (shown == 0) {
        item(key = "filter-empty") {
            val away = unheard.size
            ActivityEmpty(filter, live = hosts.size > unheard.count { connected(it.id) }, searching = searching, away = away, onConnectAll = connectAll.takeIf { away > 1 })
        }
    }
    // What the filter cannot see: the hosts that are not connected, each with its way in.
    for (host in unheard) {
        item(key = "filter-off-${host.id}") {
            NoteRow(
                stringResource(R.string.home_not_connected_line, host.label),
                if (connected(host.id)) {
                    stringResource(R.string.action_retry_now) to { onRetry(host.id) }
                } else {
                    stringResource(R.string.action_connect) to { onConnect(host) }
                },
            )
        }
    }
}

/** Rows of one or several hosts on one card, hairlines between them from the title's keyline. */
@Composable
private fun HostedRows(rows: List<HostedItem>) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(Colors.surface)) {
        rows.forEachIndexed { i, hosted ->
            if (i > 0) Box(Modifier.padding(start = 64.dp).fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(Colors.line))
            AttentionRow(hosted.item, hosted.state, hosted.ops, hosted.host)
        }
    }
}

/** A quiet line in a filtered list that says what is not there and offers the way to it. */
@Composable
private fun NoteRow(text: String, action: Pair<String, () -> Unit>) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Colors.muted, fontSize = TextStyles.label, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        RowButton(action.first, action.second)
    }
}

/** A text button under or beside a row, 48 dp high. */
@Composable
internal fun RowButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
        Text(label, color = if (enabled) Colors.accent else Colors.muted, fontWeight = FontWeight.SemiBold, fontSize = TextStyles.label)
    }
}

/**
 * What a tab is doing, in words: the state of its most pressing pane in that state's colour -
 * "waiting for approval", "failed", "done", "running" - then what else it has ("running · 1 done")
 * and, for a split, its panes. A [seen] report keeps its word, quietly. Empty for a single-pane
 * tab no program reported on.
 */
@Composable
internal fun tabDetail(panes: Int, attention: TabAttention?, seen: Boolean = false): AnnotatedString {
    val count = pluralStringResource(R.plurals.pane_count, panes, panes)
    val word = attention?.let { statusWord(it.record) }
    val also = if (attention != null && !seen) alsoWords(attention, attention.group) else emptyList()
    return buildAnnotatedString {
        var first = true
        fun separate() {
            if (!first) append(" · ")
            first = false
        }
        if (attention != null && word != null) {
            separate()
            val color = if (seen) Colors.muted else activityTint(attention.group)
            withStyle(SpanStyle(color = color, fontWeight = if (seen) FontWeight.Normal else FontWeight.Medium)) { append(word) }
            for (more in also) {
                separate()
                append(more)
            }
        }
        if (panes > 1) {
            separate()
            append(count)
        }
    }
}

/** The first line of what a program said, for the line under a waiting or failed tab. */
internal fun firstLine(text: String?): String? = text?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()

/**
 * One tab of a filtered list: the tile of the program that reported, dotted with its state's
 * colour; the tab's title; its state in words, then its session, host and how long ago the phone
 * saw the state begin; the program's message, if it gave one, in a box under them - Rex shows a
 * failure's message that way - and, for a finished or failed tab, Mark as seen. A tap opens the
 * pane that reported; a long press and the ⋮ open the tab's sheet.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
private fun AttentionRow(item: ActivityItem, state: PocketState, ops: AttentionOps, host: String?) {
    val view = state.views[item.sessionId]
    val title = view?.let { tabTitle(it, item.window, state).text } ?: item.window.label
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(item.since) {
        while (item.since != null) {
            now = System.currentTimeMillis()
            delay(30_000)
        }
    }
    val age = item.since?.let { activityAge(it, now) ?: stringResource(R.string.activity_now) }
    val progress = item.record.progress?.takeIf { item.group == ActivityGroup.Running || item.group == ActivityGroup.Waiting }
    // The dot is the tab's most pressing state, in Rex's order; the words lead with the row's own.
    val tint = activityTint(item.attention.group)
    val manageLabel = stringResource(R.string.manage_actions_for, title)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.home_action_open),
                    onLongClickLabel = manageLabel,
                    onLongClick = { ops.manage(item) },
                    onClick = { ops.open(item) },
                )
                .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.padding(top = 2.dp)) {
                ProgramTile(state.programs[item.block.id], size = 36.dp, reportedApp = item.record.app)
                Dot(tint, 8.dp, Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp), ring = Colors.surface)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Colors.ink, fontSize = TextStyles.body, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val word = (listOf(statusWord(item.record) ?: activityGroupName(item.group)) + alsoWords(item.attention, item.group)).joinToString(" · ")
                val detail = listOfNotNull(item.sessionLabel, host, progress?.let { "$it%" }, age).joinToString(" · ")
                Text(word, color = activityTint(item.group), fontSize = TextStyles.label, fontWeight = FontWeight.Medium)
                Text(detail, color = Colors.muted, fontSize = TextStyles.label)
                val message = item.record.msg?.takeIf { it.isNotBlank() }
                if (message != null) {
                    Text(
                        message,
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Colors.key)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            RoundButton(R.drawable.ic_more, manageLabel, { ops.manage(item) }, tint = Colors.muted, size = 48.dp)
        }
        // Approve and Deny for an agent's approval prompt the app knows the keys of; never a login.
        val answer = ops.answer?.takeIf { item.group == ActivityGroup.Waiting && approvalKeys(item.record) != null }
        // Reply answers a waiting program, but a login is typed into the pane, not a dialog.
        val reply = ops.reply?.takeIf { item.group == ActivityGroup.Waiting && item.record.kind != "auth" }
        val interrupt = ops.interrupt?.takeIf { item.block.id in state.busy }
        // A finished or failed row is news until seen: one tap says so, as the tab sheet's Mark as seen.
        val dismiss = item.group == ActivityGroup.Done || item.group == ActivityGroup.Failed
        if (answer != null || reply != null || interrupt != null || dismiss) {
            FlowRow(Modifier.fillMaxWidth().padding(start = 52.dp, end = 8.dp, bottom = 4.dp)) {
                if (answer != null) {
                    val approveFor = stringResource(R.string.home_approve_for, title)
                    val denyFor = stringResource(R.string.home_deny_for, title)
                    RowButton(stringResource(R.string.alerts_approve), { answer(item, true) }, Modifier.semantics { contentDescription = approveFor })
                    RowButton(stringResource(R.string.alerts_deny), { answer(item, false) }, Modifier.semantics { contentDescription = denyFor })
                }
                if (reply != null) {
                    val replyFor = stringResource(R.string.home_reply_for, title)
                    RowButton(stringResource(R.string.alerts_reply), { reply(item) }, Modifier.semantics { contentDescription = replyFor })
                }
                if (interrupt != null) {
                    val interruptFor = stringResource(R.string.home_interrupt_for, title)
                    RowButton(stringResource(R.string.alerts_interrupt), { interrupt(item) }, Modifier.semantics { contentDescription = interruptFor })
                }
                if (dismiss) {
                    val seenFor = stringResource(R.string.home_mark_seen_for, title)
                    RowButton(stringResource(R.string.home_mark_seen), { ops.dismiss(item) }, Modifier.semantics { contentDescription = seenFor })
                }
            }
        }
    }
}

/**
 * What a filter shows when nothing is in it: why, in one line. The filters only hear connected
 * hosts, so with [away] hosts not connected it says the list is the connected hosts' and offers
 * Connect all, rather than "Nothing needs you" over hosts it cannot see.
 */
@Composable
private fun ActivityEmpty(filter: HomeFilter, live: Boolean, searching: Boolean, away: Int, onConnectAll: (() -> Unit)?) {
    val partial = live && away > 0
    val text = stringResource(
        when {
            !live -> R.string.activity_offline
            searching -> R.string.search_none
            filter == HomeFilter.Running -> if (partial) R.string.filter_running_none_connected else R.string.filter_running_none
            filter == HomeFilter.Activity -> if (partial) R.string.filter_activity_none_connected else R.string.filter_activity_none
            else -> if (partial) R.string.filter_needs_you_none_connected else R.string.filter_needs_you_none
        },
    )
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (away > 0 && live) text + " · " + stringResource(R.string.home_not_connected_count, away) else text,
            color = Colors.muted,
            fontSize = TextStyles.subhead,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
        if (onConnectAll != null) RowButton(stringResource(R.string.home_connect_all), onConnectAll)
    }
}
