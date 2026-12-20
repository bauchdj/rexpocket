package me.leaver.rexpocket.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.Flow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.emptyFlow
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.ActivityGroup
import me.leaver.rexpocket.core.ActivitySection
import me.leaver.rexpocket.core.ConnectProgress
import me.leaver.rexpocket.core.Connectable
import me.leaver.rexpocket.core.ListedSession
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.SeenCheck
import me.leaver.rexpocket.core.SessionView
import me.leaver.rexpocket.core.tabProgress
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.TailnetPath
import me.leaver.rexpocket.core.TailnetStage
import me.leaver.rexpocket.core.Trouble
import me.leaver.rexpocket.core.TabAttention
import me.leaver.rexpocket.core.WindowInfo
import me.leaver.rexpocket.core.approvalKeys
import me.leaver.rexpocket.core.promptStamp
import me.leaver.rexpocket.core.paneRecords
import me.leaver.rexpocket.core.markCovers
import me.leaver.rexpocket.core.markable
import me.leaver.rexpocket.core.LaunchTemplate
import me.leaver.rexpocket.core.tabAttention
import me.leaver.rexpocket.core.tabDetails
import me.leaver.rexpocket.data.CachedHome
import me.leaver.rexpocket.data.HomeMarks
import me.leaver.rexpocket.data.SavedHost
import me.leaver.rexpocket.net.TailscaleStatus
import me.leaver.rexpocket.ui.guide.ALL_GUIDE_PLACES
import me.leaver.rexpocket.ui.guide.GuideOpens
import me.leaver.rexpocket.ui.guide.GuidePlace
import me.leaver.rexpocket.ui.guide.GuideSpot
import me.leaver.rexpocket.ui.guide.guideTarget

// The hosts, each with its sessions under it and their tabs under those: one list to search, one
// place to connect from.
//
// Everything sits on two keylines, the way the reference lines up: [KEY_MARK] for the host's mark,
// a session's name and a tab's tile, [KEY_TEXT] for every title. Trailing controls sit in 48 dp
// slots flush with the right edge, so a menu, a fold and a row's chevron share one centre line.

/** The page margin: the cards and the floating controls stand this far from the screen's edge. */
private val PAGE = 16.dp

/** The first keyline, inside the page margin: marks, session names, tiles. */
private val KEY_MARK = 16.dp

/** The second keyline, inside the page margin: every title. */
private val KEY_TEXT = 64.dp

private val TILE = 36.dp

/** One session of a host, with the tabs the phone knows of; [view] is null until it is loaded. */
private data class HomeSession(
    val session: ListedSession,
    val view: SessionView?,
    val tabs: List<WindowInfo>,
    val chip: ActivityGroup?,
    val fresh: Boolean,
    val settled: Boolean,
)

/**
 * Keeps live session rows visually settled during a brief reconnect while [displayPhase] stays
 * [Phase.Live], matching [rememberSettledPhase].
 */
internal fun isSessionSettled(state: PocketState, displayPhase: Phase, sessionId: String): Boolean =
    state.hasFreshView(sessionId) ||
        (displayPhase == Phase.Live && state.phase == Phase.Reconnecting && sessionId in state.views)

/** A tab of a host, for its sheet and its Status details. */
private data class TabRef(val hostId: String, val sessionId: String, val windowId: String)

/** A session of a host, for its sheet. */
private data class SessionRef(val hostId: String, val sessionId: String)

/** A session, or a tab of it when [windowId] is set, that a sheet asked to rename or to end or close; [name] is what it is called now. */
private data class ManageRef(val hostId: String, val sessionId: String, val windowId: String?, val name: String)

/** The panes of [windows] with a done, failed or idle report not seen yet. */
internal fun unseenPanes(state: PocketState, seen: SeenCheck, windows: List<WindowInfo>): List<String> =
    windows.flatMap { it.blocks }.mapNotNull { block ->
        block.id.takeIf { paneRecords(state, block.id).any { record -> markable(record) && !seen(block.id, record) } }
    }

/** The folds of the list, as one saveable value: which hosts and sessions are open. */
private val StringSetSaver = Saver<Set<String>, List<String>>(
    save = { it.toList() },
    restore = { it.toSet() },
)

private val HostFilterSaver = Saver<HostFilter, List<String>>(
    save = { listOf(it.mode.name, if (it.selectedHostIds == null) "all" else "selected") + it.selectedHostIds.orEmpty() },
    restore = {
        HostFilter(
            mode = HostFilterMode.entries.firstOrNull { mode -> mode.name == it.firstOrNull() } ?: HostFilterMode.All,
            selectedHostIds = if (it.getOrNull(1) == "selected") it.drop(2).toSet() else null,
        )
    },
)

@Composable
internal fun HomeScreen(
    hosts: List<SavedHost>,
    selectedHostId: String?,
    hostStates: Map<String, PocketState>,
    /** True while the open pane stands beside this list, so the tab on the right carries a mark. */
    detail: Boolean = false,
    tailnetPaths: Map<String, TailnetPath>,
    /** The network the built-in node runs, such as Tailscale, which the path says it is reached through. */
    tailnetBackend: TailnetBackend,
    /** Hosts on a tailnet go through the phone's own Tailscale app, not through a node of this app. */
    tailnetExternal: Boolean,
    /** Where the built-in node is on its way to the network; see [TailnetStage]. */
    tailnetStage: TailnetStage,
    tailnetStatus: TailscaleStatus,
    /** The steps of each host's connection while it is on its way, by host id. */
    connectProgress: Map<String, ConnectProgress>,
    opening: Opening?,
    cachedHome: (String) -> CachedHome,
    /** Which list shows: every host's tree, the Activity view, Needs you or Running. */
    filter: HomeFilter,
    onHomeFilter: (HomeFilter) -> Unit,
    /** The Activity view's arrangement and Include idle. */
    activityPrefs: ActivityPrefs,
    onActivityPrefs: (ActivityPrefs) -> Unit,
    /** Which done and failed panes were seen, by host and pane ([HomeMarks.key]). */
    seenMarks: Map<String, String>,
    /** Marks panes seen; gives back the marks they had, for the Undo. */
    onMarkSeen: (hostId: String, blockIds: List<String>) -> Map<String, String?>,
    onRestoreSeen: (Map<String, String?>) -> Unit,
    onBrowse: () -> Unit,
    onConnect: (SavedHost) -> Unit,
    onOpenSession: (SavedHost, String) -> Unit,
    onOpenTab: (SavedHost, String, String) -> Unit,
    /** Opens one pane of a tab: an activity row opens the pane whose program reported. */
    onOpenPane: (SavedHost, String, String, String) -> Unit,
    onNewSession: (SavedHost) -> Unit,
    onNewTab: (SavedHost, String) -> Unit,
    /** Each host's launch templates, by host id: New tab offers them beside a blank tab. */
    launchTemplates: Map<String, List<LaunchTemplate>>,
    onLaunchTemplates: (hostId: String, List<LaunchTemplate>) -> Unit,
    onRunTemplate: (SavedHost, sessionId: String?, LaunchTemplate) -> Unit,
    /** Renames, moves, closes and ends by id on a host: the sheets' actions, which say when one fails. */
    onManage: (hostId: String, HomeAction) -> Unit,
    onDisconnect: (String) -> Unit,
    onRetry: (String) -> Unit,
    onProbePath: (String) -> Unit,
    /** Opens the node's sign-in page. */
    onSignIn: (String) -> Unit,
    /** Starts the joined node again after it failed to start. */
    onTailnetRetry: () -> Unit,
    /** The tailnet's details sheet: the node and its devices. */
    onTailnetDetails: () -> Unit,
    /** The tailnet's own settings: join, leave, the network and its server. */
    onTailnetSettings: () -> Unit,
    /** Connects the tailnet that was disconnected by hand, or waits for a host. */
    onTailnetConnect: () -> Unit,
    /** True while the built-in tailnet is disconnected by hand: its hosts stay off, and say why. */
    tailnetOff: Boolean,
    /** The hosts a Disconnect of the tailnet took with it, as it happens: the snackbar offers to bring them back. */
    tailnetDisconnects: Flow<List<SavedHost>>,
    onTailnetReconnect: (List<SavedHost>) -> Unit,
    /** Connecting a host on another account switched its tailnet to it, as it happens: the snackbar says so, with Undo. */
    accountSwitches: Flow<AccountSwitch>,
    onAccountUndo: (AccountSwitch) -> Unit,
    /** A tailnet left from its dialog, as it happens: the snackbar offers to join it again. */
    tailnetLefts: Flow<TailnetLeft>,
    onRejoin: (TailnetLeft) -> Unit,
    /** The name of the account a host names when its tailnet runs another one, or null. */
    otherAccountOf: (SavedHost) -> String?,
    onDismissHostNotice: (String, Long) -> Unit,
    onAddHost: () -> Unit,
    onImportHosts: () -> Unit,
    /** Add host from the first run's SSH route: the dialog starts from `ssh://`, so it asks for an account. */
    onAddSshHost: () -> Unit = onAddHost,
    onEditHost: (SavedHost) -> Unit,
    onOpenSettings: () -> Unit,
    /** The person's quick replies, for Reply's dialog and the composer. */
    quickReplies: List<String> = emptyList(),
    /** The composer's drafts, by host and pane, and its Return after, by host. */
    drafts: PromptDrafts = remember { PromptDrafts() },
    /** [text] to the pane, then Return when [enter]: a Needs you row's Reply. */
    onReply: (hostId: String, sessionId: String, blockId: String, text: String, enter: Boolean) -> Unit = { _, _, _, _, _ -> },
    onInterrupt: (hostId: String, sessionId: String, blockId: String) -> Unit = { _, _, _ -> },
    /** Approve (true) or Deny the approval prompt [stamp] names, in a pane of a tab. */
    onAnswer: (hostId: String, sessionId: String, windowId: String, blockId: String, stamp: String, approve: Boolean) -> Unit = { _, _, _, _, _, _ -> },
    /** Opens Settings › Terminal › Quick replies. */
    onEditQuickReplies: (() -> Unit)? = null,
    /** What the home says of its own accord: an answer that found another prompt or no pane, a sheet action that failed. */
    notices: Flow<HomeNotice> = emptyFlow(),
) {
    var menuHost by remember { mutableStateOf<SavedHost?>(null) }
    // The pane a Reply is being written to: its dialog, then the composer for a longer prompt.
    var replyTo by remember { mutableStateOf<ReplyTarget?>(null) }
    var composeTo by remember { mutableStateOf<ReplyTarget?>(null) }
    var hostFilterOpen by remember { mutableStateOf(false) }
    // The tab whose sheet is open, and the one whose Status details are.
    var tabSheet by remember { mutableStateOf<TabRef?>(null) }
    var statusDetails by remember { mutableStateOf<TabRef?>(null) }
    // The session whose sheet is open, the home's own menu, and the rename and confirm dialogs the sheets lead to.
    var sessionSheet by remember { mutableStateOf<SessionRef?>(null) }
    var homeMenu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ManageRef?>(null) }
    var confirming by remember { mutableStateOf<ManageRef?>(null) }
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val snackScope = rememberCoroutineScope()
    // One message at a time, the newest: an Undo belongs to what was just done.
    fun snack(message: String, action: String? = null, duration: SnackbarDuration = SnackbarDuration.Short, onAction: () -> Unit = {}) {
        snackScope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(message, action, duration = duration) == SnackbarResult.ActionPerformed) onAction()
        }
    }
    val disconnectedText = stringResource(R.string.home_disconnected, tailnetBackend.displayName)
    val reconnectText = stringResource(R.string.action_reconnect)
    LaunchedEffect(tailnetDisconnects) {
        tailnetDisconnects.collect { dropped -> snack(disconnectedText, reconnectText) { onTailnetReconnect(dropped) } }
    }
    LaunchedEffect(accountSwitches) {
        accountSwitches.collect { switch ->
            val switched = context.getString(R.string.tailnet_switched_to, switch.network, switch.account)
            val gone = switch.disconnected.size
            val text = if (gone == 0) switched else {
                switched + " · " + context.resources.getQuantityString(R.plurals.tailnet_switched_hosts, gone, gone)
            }
            snack(text, context.getString(R.string.action_undo)) { onAccountUndo(switch) }
        }
    }
    LaunchedEffect(tailnetLefts) {
        tailnetLefts.collect { left ->
            val text = context.getString(if (left.forgotSignIn) R.string.tailnet_left_forgot else R.string.tailnet_left, left.name)
            snack(text, context.getString(R.string.tailnet_rejoin)) { onRejoin(left) }
        }
    }
    fun seenOn(hostId: String): SeenCheck = { block, record -> markCovers(seenMarks[HomeMarks.key(hostId, block)], record) }
    val markSeen: (String, List<String>) -> Unit = { hostId, blocks ->
        val before = onMarkSeen(hostId, blocks)
        snack(context.getString(R.string.home_marked_seen), context.getString(R.string.action_undo)) { onRestoreSeen(before) }
    }
    // What the person was looking at survives the window being rebuilt under it, which a resize in
    // a free-form window does: the search stays open on its query, and the folds stay folded.
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var hostFilter by rememberSaveable(stateSaver = HostFilterSaver) { mutableStateOf(HostFilter()) }
    var collapsedHosts by rememberSaveable(stateSaver = StringSetSaver) { mutableStateOf(emptySet<String>()) }
    var collapsedSessions by rememberSaveable(stateSaver = StringSetSaver) { mutableStateOf(emptySet<String>()) }
    val templateSheets = rememberSaveable(saver = TemplateSheets.Saver) { TemplateSheets() }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val closeSearch: () -> Unit = {
        searchOpen = false
        query = ""
        keyboard?.hide()
    }

    LaunchedEffect(searchOpen) {
        if (searchOpen) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
    // Back closes the search first, as the platform's search does.
    BackHandler(enabled = searchOpen, onBack = closeSearch)
    // Help asked for a place on this screen: nothing of the screen's over it, and the list where the
    // control is.
    var scrollToEnd by remember { mutableIntStateOf(0) }
    GuideOpens(ALL_GUIDE_PLACES) { asked ->
        menuHost = null
        hostFilterOpen = false
        tabSheet = null
        statusDetails = null
        when (asked.place) {
            GuidePlace.HostSheet -> menuHost = hosts.firstOrNull { it.id == asked.hostId }
            GuidePlace.Home -> closeSearch()
            GuidePlace.HomeList, GuidePlace.HomeEnd -> {
                onBrowse()
                closeSearch()
                if (filter != HomeFilter.All) onHomeFilter(HomeFilter.All)
                hostFilter = HostFilter()
                if (asked.place == GuidePlace.HomeEnd) scrollToEnd = asked.serial
            }
            else -> Unit
        }
    }

    if (hosts.isEmpty()) {
        EmptyHome(
            tailnetBackend = tailnetBackend,
            tailnetExternal = tailnetExternal,
            tailnetStage = tailnetStage,
            tailnetStatus = tailnetStatus,
            onAdd = onAddHost,
            onAddSsh = onAddSshHost,
            onImport = onImportHosts,
            onJoinTailnet = onTailnetSettings,
            onTailnetDetails = onTailnetDetails,
            onTailnetConnect = onTailnetConnect,
            onSignIn = onSignIn,
            onTailnetRetry = onTailnetRetry,
        )
    } else {
        val listState = rememberLazyListState()
        // The end of the list, once the filter and search above have changed the list.
        LaunchedEffect(scrollToEnd) {
            if (scrollToEnd == 0) return@LaunchedEffect
            repeat(2) { withFrameNanos { } }
            listState.scrollToItem((listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
            scrollToEnd = 0
        }
        // A user's drag supersedes automatic restore. Restoring the list position or
        // scrolling after an explicit open must not cancel that open.
        if (opening == null) {
            LaunchedEffect(listState, onBrowse) {
                listState.interactionSource.interactions.filterIsInstance<DragInteraction.Start>().collect { onBrowse() }
            }
        }
        val q = query.trim().lowercase()
        val settledPhases = hosts.associate { host ->
            host.id to key(host.id) { rememberSettledPhase((hostStates[host.id] ?: PocketState()).phase) }
        }
        // Visibility is independent from the connections and alerts owned by the model.
        val visibleHosts = hosts.filter { hostFilter.includes(it.id, hostStates[it.id]?.phase) }
        // The tree is the All list; a filter lists rows of its own.
        val rows: List<Pair<SavedHost, List<HomeSession>>> = if (filter != HomeFilter.All) emptyList() else visibleHosts.mapNotNull { host ->
            val state = hostStates[host.id] ?: PocketState()
            val displayPhase = settledPhases[host.id] ?: state.phase
            val cached = cachedHome(host.id)
            val allSessions = if (state.phase == Phase.Live || state.sessions.isNotEmpty()) state.sessions else cached.sessions
            val hostMatch = q.isEmpty() || host.label.lowercase().contains(q) || host.host.contains(q)
            val sessions = allSessions.mapNotNull { session ->
                val view = state.views[session.id] ?: cached.views[session.id]
                val tabs = view?.windows.orEmpty()
                val labelMatch = hostMatch || session.label.lowercase().contains(q)
                val shownTabs = if (labelMatch || view == null) tabs else tabs.filter { tabTitle(view, it, state).text.lowercase().contains(q) }
                if (!labelMatch && shownTabs.isEmpty()) return@mapNotNull null
                val fresh = state.hasFreshView(session.id)
                val settled = isSessionSettled(state, displayPhase, session.id)
                HomeSession(session, view, shownTabs, sessionChip(tabs, state, seenOn(host.id)), fresh = fresh, settled = settled)
            }
            if (sessions.isEmpty() && !hostMatch) return@mapNotNull null
            host to sessions
        }
        // The filters list the connected hosts the host filter shows: only a live connection hears a host's programs.
        val connectedHosts = visibleHosts.filter { it.id in hostStates }
        // Hosts the filters do not hear: not connected, or asked to and not getting through (a
        // connection that failed, or keeps dialing and says why). One just on its way is not.
        val unheard = visibleHosts.filter { host ->
            val st = hostStates[host.id]
            st == null || (st.phase != Phase.Live && (st.phase == Phase.Failed || st.problem != null))
        }
        val needsYou = connectedHosts.sumOf { h -> filterSections(hostStates.getValue(h.id), HomeFilter.NeedsYou, seenOn(h.id)).sumOf { it.items.size } }
        val running = connectedHosts.sumOf { h -> filterSections(hostStates.getValue(h.id), HomeFilter.Running, seenOn(h.id)).sumOf { it.items.size } }
        val filtered: Map<String, List<ActivitySection>> = if (filter == HomeFilter.All) {
            emptyMap()
        } else {
            connectedHosts.associate { h ->
                val st = hostStates.getValue(h.id)
                h.id to searched(filterSections(st, filter, seenOn(h.id), activityPrefs), st, query)
            }
        }
        // What a filtered row's buttons do, on its host. Reply, Interrupt, Approve and Deny are for
        // where something may wait on the person: Needs you and Activity.
        val answers = filter == HomeFilter.NeedsYou || filter == HomeFilter.Activity
        fun opsFor(host: SavedHost) = AttentionOps(
            open = { item -> onOpenPane(host, item.sessionId, item.window.id, item.block.id) },
            manage = { item -> onBrowse(); tabSheet = TabRef(host.id, item.sessionId, item.window.id) },
            dismiss = { item ->
                hostStates[host.id]?.let { st ->
                    unseenPanes(st, seenOn(host.id), listOf(item.window)).takeIf { it.isNotEmpty() }?.let { markSeen(host.id, it) }
                }
            },
            reply = if (answers) {
                { item -> replyTo = ReplyTarget(host.id, item.sessionId, item.block.id, paneTitle(item.block, item.record, hostStates[host.id]?.programs?.get(item.block.id))) }
            } else {
                null
            },
            interrupt = if (answers) {
                { item -> onInterrupt(host.id, item.sessionId, item.block.id) }
            } else {
                null
            },
            answer = if (answers) {
                { item, approve -> onAnswer(host.id, item.sessionId, item.window.id, item.block.id, promptStamp(item.record), approve) }
            } else {
                null
            },
        )
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Column(Modifier.fillMaxSize().background(Colors.bg).statusBarsPadding().imePadding()) {
            if (searchOpen) {
                SearchBar(query = query, focus = focus, onQuery = { query = it }, onClose = closeSearch)
            }
            FilterChips(
                filter = filter,
                needsYou = needsYou,
                running = running,
                onFilter = { onBrowse(); onHomeFilter(it) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = PAGE, vertical = 4.dp).guideTarget(GuideSpot.HomeFilters),
                partial = unheard.isNotEmpty(),
            )
            Box(Modifier.weight(1f)) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(
                        start = PAGE,
                        end = PAGE,
                        top = if (searchOpen) 0.dp else 8.dp,
                        // Clear of the floating controls, so the last tab can be scrolled above them.
                        bottom = if (searchOpen) 16.dp else navBottom + 104.dp,
                    ),
                ) {
                    // The tailnet's line leads the list it carries, quiet once the phone is on it.
                    if (filter == HomeFilter.All && q.isEmpty()) {
                        item(key = "tailnet") {
                            TailnetStatusCard(
                                backend = tailnetBackend,
                                stage = tailnetStage,
                                status = tailnetStatus,
                                hostsNeedingTailnet = hosts.count { it.viaTailscale },
                                onDetails = onTailnetDetails,
                                onSignIn = onSignIn,
                                onSettings = onTailnetSettings,
                                onRetry = onTailnetRetry,
                                onConnect = onTailnetConnect,
                                modifier = Modifier.padding(bottom = 12.dp),
                                external = tailnetExternal,
                            )
                        }
                    }
                    if (filter != HomeFilter.All) {
                        filteredHome(
                            filter = filter,
                            prefs = activityPrefs,
                            onPrefs = onActivityPrefs,
                            hosts = connectedHosts.map { h -> FilteredHost(h, hostStates.getValue(h.id), seenOn(h.id), filtered.getValue(h.id)) },
                            searching = q.isNotEmpty(),
                            unheard = unheard,
                            connected = { it in hostStates },
                            opsFor = { opsFor(it) },
                            onConnect = onConnect,
                            onRetry = onRetry,
                        )
                    }
                    rows.forEachIndexed { index, (host, sessions) ->
                        val state = hostStates[host.id] ?: PocketState()
                        val displayPhase = settledPhases[host.id] ?: state.phase
                        val connected = host.id in hostStates
                        val hostExpanded = host.id !in collapsedHosts || searchOpen
                        item(key = "host-${host.id}") {
                            if (index > 0) Spacer(Modifier.height(12.dp))
                            HostHeader(
                                host = host,
                                live = connected,
                                status = if (connected) hostStatusText(host, state.copy(phase = displayPhase)) else null,
                                parked = if (connected || !host.viaTailscale) {
                                    null
                                } else {
                                    otherAccountOf(host)?.let { stringResource(R.string.host_parked_other_account, it) }
                                        ?: if (tailnetOff) stringResource(R.string.host_parked_tailnet_off, tailnetBackend.displayName) else null
                                },
                                phase = if (connected) displayPhase else null,
                                sessionCount = sessions.size,
                                expanded = hostExpanded,
                                onToggle = {
                                    if (connected) {
                                        onBrowse()
                                        collapsedHosts = if (hostExpanded) collapsedHosts + host.id else collapsedHosts - host.id
                                    } else {
                                        onConnect(host)
                                    }
                                },
                                canCreate = opening?.isCreate != true && state.phase != Phase.Failed,
                                onNewSession = { onNewSession(host) },
                                onMenu = { onBrowse(); menuHost = host },
                                menuTarget = index == 0,
                            )
                            if (connected) HostStatus(
                                state = state,
                                path = tailnetPaths[host.id],
                                network = tailnetBackend.displayName,
                                progress = connectProgress[host.id],
                                stage = tailnetStage,
                                authUrl = tailnetStatus.authUrl,
                                onRetry = { onRetry(host.id) },
                                onProbe = { onProbePath(host.id) },
                                onDismiss = { onDismissHostNotice(host.id, it) },
                                onSignIn = onSignIn,
                                onDevices = onTailnetDetails,
                                onTailnet = onTailnetSettings,
                            )
                        }
                        if (hostExpanded) {
                            sessions.forEach { row ->
                                val sessionKey = sessionRowKey(host.id, row.session.id)
                                val sessionExpanded = sessionKey !in collapsedSessions || searchOpen
                                val sessionOpening = opening?.takeIf { it.hostId == host.id && it.sessionId == row.session.id }
                                val openingThis = sessionOpening != null
                                item(key = sessionRowKey(host.id, row.session.id)) {
                                    SessionHeader(
                                        row = row,
                                        opening = openingThis,
                                        expanded = sessionExpanded,
                                        onToggle = {
                                            onBrowse()
                                            collapsedSessions = if (sessionExpanded) collapsedSessions + sessionKey else collapsedSessions - sessionKey
                                        },
                                        onNewTab = { onBrowse(); templateSheets.open(host.id, row.session.id) },
                                        onManage = if (connected) {
                                            { onBrowse(); sessionSheet = SessionRef(host.id, row.session.id) }
                                        } else {
                                            null
                                        },
                                    )
                                }
                                if (sessionExpanded) {
                                    item(key = tabsRowKey(host.id, row.session.id)) {
                                        if (row.tabs.isEmpty()) {
                                            EmptyTabs(
                                                text = when {
                                                    openingThis -> stringResource(R.string.session_opening)
                                                    !row.settled -> stringResource(R.string.session_cached)
                                                    else -> stringResource(R.string.no_tabs)
                                                },
                                                canOpen = !row.fresh && !openingThis && state.phase != Phase.Failed,
                                                onOpen = { onOpenSession(host, row.session.id) },
                                            )
                                        } else {
                                            TabCard(
                                                hostId = host.id,
                                                row = row,
                                                state = state,
                                                opening = sessionOpening,
                                                open = detail && row.settled && selectedHostId == host.id && state.activeSessionId == row.session.id,
                                                seen = seenOn(host.id),
                                                onOpen = { windowId -> onOpenTab(host, row.session.id, windowId) },
                                                onManage = { windowId -> onBrowse(); tabSheet = TabRef(host.id, row.session.id, windowId) },
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                    }
                                }
                            }
                        }
                    }
                    if (filter == HomeFilter.All && rows.isEmpty()) {
                        item(key = "no-matching-hosts") {
                            NotFound(
                                text = stringResource(when {
                                    visibleHosts.isEmpty() && hostFilter.mode == HostFilterMode.Online -> R.string.host_filter_no_online
                                    visibleHosts.isEmpty() && hostFilter.mode == HostFilterMode.Selected -> R.string.host_filter_no_selected
                                    else -> R.string.search_none
                                }),
                                onReset = {
                                    onBrowse()
                                    hostFilter = hostFilter.copy(mode = HostFilterMode.All)
                                    closeSearch()
                                },
                            )
                        }
                    }
                    // The list is the only place a host is added from, so the way to add one is at
                    // the end of it - above it, there is nothing until a host exists.
                    if (!searchOpen && filter == HomeFilter.All && hosts.isNotEmpty()) {
                        item(key = "add-host") {
                            Spacer(Modifier.height(12.dp))
                            AddHostRow(onClick = { onBrowse(); onAddHost() }, modifier = Modifier.guideTarget(GuideSpot.HomeAddHost))
                            ImportHostsRow(onClick = { onBrowse(); onImportHosts() }, modifier = Modifier.guideTarget(GuideSpot.HomeImportHosts))
                        }
                    }
                }
                if (!searchOpen) {
                    FloatingControls(
                        hostFilterMode = hostFilter.mode,
                        onHostFilter = { onBrowse(); hostFilterOpen = true },
                        onSettings = { onBrowse(); onOpenSettings() },
                        onSearch = { onBrowse(); searchOpen = true },
                        onMenu = { onBrowse(); homeMenu = true },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
                // Clear of the floating controls while they are up.
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (searchOpen) 8.dp else navBottom + 96.dp))
            }
        }
    }

    if (hostFilterOpen) {
        HostFilterSheet(
            hosts = hosts,
            hostStates = hostStates,
            filter = hostFilter,
            onMode = { hostFilter = hostFilter.selectMode(it, hosts.map { host -> host.id }) },
            onToggle = { hostFilter = hostFilter.toggle(it, hosts.map { host -> host.id }) },
            onDismiss = { hostFilterOpen = false },
        )
    }

    tabSheet?.let { ref ->
        val host = hosts.firstOrNull { it.id == ref.hostId }
        val state = hostStates[ref.hostId]
        val view = state?.views?.get(ref.sessionId)
        val window = view?.windows?.firstOrNull { it.id == ref.windowId }
        if (host != null && state != null && view != null && window != null) {
            val unseen = unseenPanes(state, seenOn(host.id), listOf(window))
            // Renaming, moving and closing need Rex now; Open and the status do not.
            val live = state.phase == Phase.Live
            val why = if (live) null else stringResource(R.string.host_not_connected)
            val title = tabTitle(view, window, state).text
            ActionSheet(onDismiss = { tabSheet = null }, title = title) {
                Group {
                    SheetItem(stringResource(R.string.home_action_open), icon = R.drawable.ic_open_in_new) {
                        onOpenTab(host, ref.sessionId, ref.windowId)
                    }
                    SheetItem(stringResource(R.string.home_rename), icon = R.drawable.ic_edit, enabled = live, detail = why) {
                        renaming = ManageRef(host.id, ref.sessionId, ref.windowId, window.label)
                    }
                }
                Group {
                    if (unseen.isNotEmpty()) {
                        SheetItem(stringResource(R.string.home_mark_seen), icon = R.drawable.ic_check) { markSeen(host.id, unseen) }
                    }
                    SheetItem(stringResource(R.string.status_details), icon = R.drawable.ic_eye) { statusDetails = ref }
                }
                val waiting = tabAttention(window, state, seenOn(host.id))?.takeIf { it.group == ActivityGroup.Waiting }
                val busy = waiting?.block?.takeIf { it.id in state.busy } ?: window.blocks.firstOrNull { it.id in state.busy }
                if (waiting != null || busy != null) {
                    Group {
                        if (waiting != null) {
                            val record = waiting.record
                            val block = waiting.block
                            if (approvalKeys(record) != null) {
                                val stamp = promptStamp(record)
                                SheetItem(stringResource(R.string.alerts_approve), icon = R.drawable.ic_check, enabled = live, detail = why) {
                                    onAnswer(host.id, ref.sessionId, window.id, block.id, stamp, true)
                                }
                                SheetItem(stringResource(R.string.alerts_deny), icon = R.drawable.ic_block, enabled = live, detail = why) {
                                    onAnswer(host.id, ref.sessionId, window.id, block.id, stamp, false)
                                }
                            }
                            if (record.kind != "auth") {
                                SheetItem(stringResource(R.string.alerts_reply), icon = R.drawable.ic_return, enabled = live, detail = why) {
                                    replyTo = ReplyTarget(host.id, ref.sessionId, block.id, paneTitle(block, record, state.programs[block.id]))
                                }
                            }
                        }
                        if (busy != null) {
                            SheetItem(stringResource(R.string.alerts_interrupt), icon = R.drawable.ic_stop, enabled = live, detail = why) {
                                onInterrupt(host.id, ref.sessionId, busy.id)
                            }
                        }
                    }
                }
                MoveRows(view.windows.indexOf(window), view.windows.size, why) { to ->
                    onManage(host.id, HomeAction.MoveTab(ref.sessionId, ref.windowId, to))
                }
                Group {
                    SheetItem(stringResource(R.string.home_close_tab), Colors.danger, icon = R.drawable.ic_close, enabled = live, detail = why) {
                        confirming = ManageRef(host.id, ref.sessionId, ref.windowId, title)
                    }
                }
            }
        }
    }

    statusDetails?.let { ref ->
        val state = hostStates[ref.hostId]
        val view = state?.views?.get(ref.sessionId)
        val details = state?.let { tabDetails(it, ref.windowId) { block -> seenMarks[HomeMarks.key(ref.hostId, block)] } }
        if (state != null && view != null && details != null) {
            StatusDetailsSheet(tabTitle(view, details.window, state).text, details) { statusDetails = null }
        }
    }

    replyTo?.let { target ->
        ReplyDialog(
            title = stringResource(R.string.home_reply_title, target.title),
            onDismiss = { replyTo = null },
            quickReplies = quickReplies,
            onCompose = { text ->
                val key = PromptDrafts.key(target.hostId, target.blockId)
                if (text.isNotBlank()) drafts[key] = joinReply(drafts[key], text)
                replyTo = null
                composeTo = target
            },
        ) { text ->
            replyTo = null
            onReply(target.hostId, target.sessionId, target.blockId, text, true)
        }
    }

    composeTo?.let { target ->
        val key = PromptDrafts.key(target.hostId, target.blockId)
        PromptComposer(
            target = target.title,
            draft = drafts[key],
            onDraft = { drafts[key] = it },
            quickReplies = quickReplies,
            // Return after, as the person last chose it on this host.
            enterAfter = drafts.enterAfter(target.hostId),
            onEnterAfter = { drafts.setEnterAfter(target.hostId, it) },
            onSend = { text, enter ->
                onReply(target.hostId, target.sessionId, target.blockId, text, enter)
                // The draft is for the prompt just sent.
                if (drafts[key] == text) drafts[key] = ""
            },
            onEditReplies = onEditQuickReplies,
            onDismiss = { composeTo = null },
        )
    }

    LaunchedEffect(notices) {
        notices.collect { notice ->
            when (notice) {
                // Nothing was typed: the pane opens, so the person sees what it asks now. A toast,
                // as the home it would be a snackbar of goes as the terminal comes up.
                is HomeNotice.PromptChanged -> {
                    toast(context, context.getString(R.string.home_prompt_changed))
                    hosts.firstOrNull { it.id == notice.hostId }?.let { onOpenPane(it, notice.sessionId, notice.windowId, notice.blockId) }
                }
                HomeNotice.NotAnswered -> snack(context.getString(R.string.home_answer_failed))
                is HomeNotice.Failed -> snack(
                    context.getString(notice.action.failedText(), notice.detail),
                    context.getString(R.string.action_retry),
                    SnackbarDuration.Long,
                ) { onManage(notice.hostId, notice.action) }
            }
        }
    }

    sessionSheet?.let { ref ->
        val host = hosts.firstOrNull { it.id == ref.hostId }
        val state = hostStates[ref.hostId]
        val session = state?.sessions?.firstOrNull { it.id == ref.sessionId }
        if (host != null && state != null && session != null) {
            val view = state.views[ref.sessionId]
            val name = view?.label ?: session.label
            val live = state.phase == Phase.Live
            val why = if (live) null else stringResource(R.string.host_not_connected)
            val key = sessionRowKey(host.id, ref.sessionId)
            val folded = key in collapsedSessions
            val unseen = unseenPanes(state, seenOn(host.id), view?.windows.orEmpty())
            ActionSheet(onDismiss = { sessionSheet = null }, title = name) {
                Group {
                    SheetItem(stringResource(R.string.home_action_open), icon = R.drawable.ic_open_in_new) {
                        onOpenSession(host, ref.sessionId)
                    }
                    SheetItem(stringResource(R.string.menu_new_tab), icon = R.drawable.ic_add, enabled = live, detail = why) {
                        templateSheets.open(host.id, ref.sessionId)
                    }
                    SheetItem(stringResource(R.string.home_rename), icon = R.drawable.ic_edit, enabled = live, detail = why) {
                        renaming = ManageRef(host.id, ref.sessionId, null, view?.label ?: session.label)
                    }
                }
                Group {
                    SheetItem(
                        stringResource(if (folded) R.string.home_action_expand else R.string.home_action_collapse),
                        icon = R.drawable.ic_expand,
                    ) {
                        collapsedSessions = if (folded) collapsedSessions - key else collapsedSessions + key
                    }
                    if (unseen.isNotEmpty()) {
                        SheetItem(stringResource(R.string.home_mark_all_seen), icon = R.drawable.ic_check) { markSeen(host.id, unseen) }
                    }
                }
                MoveRows(state.sessions.indexOfFirst { it.id == ref.sessionId }, state.sessions.size, why) { to ->
                    onManage(host.id, HomeAction.MoveSession(ref.sessionId, to))
                }
                Group {
                    SheetItem(stringResource(R.string.home_end_session), Colors.danger, icon = R.drawable.ic_close, enabled = live, detail = why) {
                        confirming = ManageRef(host.id, ref.sessionId, null, name)
                    }
                }
            }
        }
    }

    if (homeMenu) {
        // What the list shows now, as the host filter narrows it; Disconnect all lets go of every connection.
        val visible = hosts.filter { hostFilter.includes(it.id, hostStates[it.id]?.phase) }
        val away = visible.filter { it.id !in hostStates }
        val on = hosts.filter { it.id in hostStates }
        val unseen = unseenByHost(visible.map { it.id }, hostStates) { seenOn(it) }
        ActionSheet(onDismiss = { homeMenu = false }, title = stringResource(R.string.home_menu)) {
            Group {
                SheetItem(stringResource(R.string.home_expand_all), icon = R.drawable.ic_expand) {
                    val before = collapsedHosts to collapsedSessions
                    collapsedHosts = emptySet()
                    collapsedSessions = emptySet()
                    snack(context.getString(R.string.home_expanded_all), context.getString(R.string.action_undo)) {
                        collapsedHosts = before.first
                        collapsedSessions = before.second
                    }
                }
                SheetItem(stringResource(R.string.home_collapse_all), icon = R.drawable.ic_expand) {
                    val before = collapsedHosts
                    collapsedHosts = collapsedHosts + visible.filter { it.id in hostStates }.map { it.id }
                    snack(context.getString(R.string.home_collapsed_all), context.getString(R.string.action_undo)) { collapsedHosts = before }
                }
                if (unseen.isNotEmpty()) {
                    SheetItem(stringResource(R.string.home_mark_all_seen), icon = R.drawable.ic_check) {
                        val before = HashMap<String, String?>()
                        unseen.forEach { (hostId, panes) -> before.putAll(onMarkSeen(hostId, panes)) }
                        snack(context.getString(R.string.home_marked_seen), context.getString(R.string.action_undo)) { onRestoreSeen(before) }
                    }
                }
            }
            if (away.isNotEmpty() || on.isNotEmpty()) {
                Group {
                    if (away.isNotEmpty()) {
                        SheetItem(stringResource(R.string.home_connect_all), icon = R.drawable.ic_host) { away.forEach(onConnect) }
                    }
                    if (on.isNotEmpty()) {
                        SheetItem(stringResource(R.string.home_disconnect_all), Colors.danger, icon = R.drawable.ic_disconnect) {
                            on.forEach { onDisconnect(it.id) }
                            snack(context.getString(R.string.home_disconnected_all), context.getString(R.string.action_reconnect)) {
                                on.forEach(onConnect)
                            }
                        }
                    }
                }
            }
        }
    }

    renaming?.let { target ->
        val tab = target.windowId
        RenameDialog(
            title = stringResource(if (tab != null) R.string.menu_rename_tab else R.string.menu_rename_session),
            current = target.name,
            onDismiss = { renaming = null },
        ) { label ->
            renaming = null
            onManage(
                target.hostId,
                if (tab != null) HomeAction.RenameTab(target.sessionId, tab, label) else HomeAction.RenameSession(target.sessionId, label),
            )
        }
    }

    confirming?.let { target ->
        val tab = target.windowId
        HomeConfirmDialog(
            title = stringResource(if (tab != null) R.string.confirm_close_tab else R.string.confirm_kill_session, target.name),
            body = stringResource(if (tab != null) R.string.confirm_close_tab_body else R.string.confirm_kill_session_body),
            confirm = stringResource(if (tab != null) R.string.menu_close_tab else R.string.menu_kill_session),
            onDismiss = { confirming = null },
        ) {
            confirming = null
            onManage(
                target.hostId,
                if (tab != null) HomeAction.CloseTab(target.sessionId, tab) else HomeAction.EndSession(target.sessionId),
            )
        }
    }

    menuHost?.let { host ->
        ActionSheet(onDismiss = { menuHost = null }, title = host.label) {
            Group {
                SheetItem(stringResource(R.string.session_new), icon = R.drawable.ic_add) {
                    menuHost = null
                    onNewSession(host)
                }
                if (host.id in hostStates) {
                    SheetItem(stringResource(R.string.menu_new_tab), icon = R.drawable.ic_command) {
                        menuHost = null
                        val st = hostStates[host.id]
                        templateSheets.open(host.id, st?.activeSessionId ?: st?.sessions?.firstOrNull()?.id)
                    }
                }
                SheetItem(stringResource(R.string.action_edit_host), icon = R.drawable.ic_edit, modifier = Modifier.guideTarget(GuideSpot.HostEdit)) {
                    menuHost = null
                    onEditHost(host)
                }
                if (host.id in hostStates) {
                    SheetItem(stringResource(R.string.action_disconnect), Colors.danger, icon = R.drawable.ic_disconnect) {
                        menuHost = null
                        onDisconnect(host.id)
                    }
                }
            }
            TileGroup(Connectable.host(host.id), host.label.ifBlank { host.host })
        }
    }

    TemplateSheetsHost(
        sheets = templateSheets,
        hosts = hosts,
        templatesOf = { launchTemplates[it].orEmpty() },
        sessionName = { hostId, sessionId ->
            hostStates[hostId]?.let { st -> st.views[sessionId]?.label ?: st.sessions.firstOrNull { it.id == sessionId }?.label }
        },
        onSet = onLaunchTemplates,
        onRun = onRunTemplate,
        snack = { message, action, onAction -> snack(message, action, onAction = onAction) },
        onBlank = { host, sessionId -> if (sessionId != null) onNewTab(host, sessionId) else onNewSession(host) },
    )
}

/** The fold's chevron: down while open, turned to point right while folded. */
@Composable
private fun FoldChevron(expanded: Boolean, size: Dp = 48.dp) {
    val turn by animateFloatAsState(if (expanded) 0f else -90f, label = "fold")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Glyph(R.drawable.ic_expand, Colors.muted, Modifier.rotate(turn))
    }
}

/**
 * One host: its mark, its name with the connection's dot, and what it is doing. Tapping it folds
 * its sessions, or connects it when it is not the one open; the menu edits it.
 */
@Composable
private fun HostHeader(
    host: SavedHost,
    live: Boolean,
    status: String?,
    /** Why a host that is not connected stays off though nothing is wrong with it; null otherwise. */
    parked: String?,
    phase: Phase?,
    sessionCount: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    canCreate: Boolean,
    onNewSession: () -> Unit,
    onMenu: () -> Unit,
    /** True for the first host's, whose buttons Help points at. */
    menuTarget: Boolean = false,
) {
    val folded = stringResource(R.string.state_folded)
    Layout(
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(Radius.card))
            .clickable(onClick = onToggle)
            .semantics { if (live && !expanded) stateDescription = folded }
            .padding(start = KEY_MARK),
        content = {
            // Use the leading slot for the fold affordance so the host name stays readable.
            if (live) {
                FoldChevron(expanded, size = 24.dp)
            } else {
                Glyph(R.drawable.ic_host, Colors.muted, size = 24.dp)
            }
            Column(Modifier.padding(vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        host.label,
                        color = Colors.ink,
                        fontSize = TextStyles.title,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (live) {
                        Spacer(Modifier.width(8.dp))
                        Dot(phaseTint(phase ?: Phase.Idle), 8.dp)
                    }
                }
                Text(
                    (if (live) status.orEmpty() else parked ?: stringResource(R.string.host_not_connected)) +
                        if (sessionCount > 0) " · " + pluralStringResource(R.plurals.session_count, sessionCount, sessionCount) else "",
                    color = Colors.muted,
                    fontSize = TextStyles.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            NewSessionButton(canCreate, onNewSession, Modifier.guideTarget(GuideSpot.HostNew.takeIf { menuTarget }))
            RoundButton(
                R.drawable.ic_more,
                stringResource(R.string.action_more),
                onMenu,
                modifier = Modifier.guideTarget(GuideSpot.HostActions.takeIf { menuTarget }),
                tint = Colors.muted,
                size = 48.dp,
            )
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val leading = measurables[0].measure(loose)
        val action = measurables[2].measure(loose)
        val more = measurables[3].measure(loose)
        val textStart = (KEY_TEXT - KEY_MARK).roundToPx()
        val maxWidth = constraints.maxWidth
        val inlineTitleWidth = (maxWidth - textStart - action.width - more.width).coerceAtLeast(0)
        val stack = inlineTitleWidth < 120.dp.roundToPx()
        val titleMaxWidth = if (stack) (maxWidth - textStart - more.width).coerceAtLeast(0) else inlineTitleWidth
        val title = measurables[1].measure(loose.copy(maxWidth = titleMaxWidth))
        if (!stack) {
            val height = maxOf(constraints.minHeight, leading.height, title.height, action.height, more.height)
            layout(maxWidth, height) {
                leading.placeRelative(0, (height - leading.height) / 2)
                title.placeRelative(textStart, (height - title.height) / 2)
                val actionX = (maxWidth - more.width - action.width).coerceAtLeast(textStart + title.width)
                action.placeRelative(actionX, (height - action.height) / 2)
                more.placeRelative(maxWidth - more.width, (height - more.height) / 2)
            }
        } else {
            val topHeight = maxOf(leading.height, title.height, more.height)
            val height = maxOf(constraints.minHeight, topHeight + action.height)
            val actionX = (textStart - 10.dp.roundToPx()).coerceAtLeast(0)
            layout(maxWidth, height) {
                leading.placeRelative(0, (topHeight - leading.height) / 2)
                title.placeRelative(textStart, (topHeight - title.height) / 2)
                more.placeRelative(maxWidth - more.width, (topHeight - more.height) / 2)
                action.placeRelative(actionX, topHeight)
            }
        }
    }
}

/**
 * The line under a connected host: the step its connection is on while it connects, why it is not
 * live - with the fix next to Retry when there is one: sign in, the device list, join - and how the
 * tailnet carries it once it is.
 */
@Composable
private fun HostStatus(
    state: PocketState,
    path: TailnetPath?,
    network: String,
    progress: ConnectProgress?,
    stage: TailnetStage,
    authUrl: String,
    onRetry: () -> Unit,
    onProbe: () -> Unit,
    onDismiss: (Long) -> Unit,
    onSignIn: (String) -> Unit,
    onDevices: () -> Unit,
    onTailnet: () -> Unit,
) {
    val problem = rememberSettledProblem(state.phase, state.problem.takeIf { state.phase != Phase.Live })
    if (problem == null && progress != null && state.phase != Phase.Live) {
        ConnectProgressLine(progress, stage, network, Modifier.padding(start = KEY_TEXT, end = 12.dp))
    }
    if (problem != null) {
        val fix: Pair<String, () -> Unit>? = when (problem.trouble) {
            Trouble.TailnetNeedsLogin ->
                if (authUrl.isNotBlank()) stringResource(R.string.action_sign_in) to { onSignIn(authUrl) }
                else stringResource(R.string.action_devices) to onDevices
            Trouble.TailnetPeerUnknown, Trouble.TailnetPeerOffline -> stringResource(R.string.action_devices) to onDevices
            Trouble.TailnetNotJoined -> stringResource(R.string.action_join) to onTailnet
            Trouble.Tailnet -> stringResource(R.string.action_tailnet_settings) to onTailnet
            else -> null
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(Radius.chip)).clickable(onClick = onRetry)
                .padding(start = KEY_TEXT, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(problemText(problem, state.endpointLabel, network), color = Colors.danger, fontSize = TextStyles.label, modifier = Modifier.weight(1f))
            if (fix != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    fix.first,
                    color = Colors.accent,
                    fontSize = TextStyles.label,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(Radius.chip)).clickable(role = Role.Button, onClick = fix.second)
                        .padding(horizontal = 6.dp, vertical = 10.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_retry_now), color = Colors.accent, fontSize = TextStyles.label, fontWeight = FontWeight.Medium)
        }
    }
    if (problem == null) state.notice?.let { notice ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(Radius.chip))
                .clickable { onDismiss(notice.id) }.padding(start = KEY_TEXT, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(problemText(notice.problem, state.endpointLabel), color = Colors.danger,
                fontSize = TextStyles.label, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.action_dismiss), color = Colors.accent, fontSize = TextStyles.label)
        }
    }
    if (path != null) {
        val (text, color) = pathText(path, network)
        Text(
            text,
            color = color,
            fontSize = TextStyles.label,
            modifier = Modifier.padding(start = KEY_TEXT - 8.dp, bottom = 4.dp).clip(RoundedCornerShape(Radius.chip))
                .clickable(onClick = onProbe).padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/**
 * A session under its host, as the reference writes it: a quiet group label with its tab count, the
 * plus that makes a tab in it, and the fold. A chip says its most pressing state.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun SessionHeader(
    row: HomeSession,
    opening: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onNewTab: () -> Unit,
    /** Opens the session's sheet: a long press, and TalkBack's action; null where there is no connection to manage it on. */
    onManage: (() -> Unit)?,
) {
    val manageLabel = stringResource(R.string.manage_actions_for, row.session.label)
    val tabs = row.view?.windows?.size ?: 0
    val detail = when {
        opening -> stringResource(R.string.session_opening)
        !row.settled -> stringResource(R.string.session_cached)
        row.view != null -> pluralStringResource(R.plurals.session_window_count, tabs, tabs)
        else -> null
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.chip))
            .alpha(if (row.settled) 1f else 0.6f)
            .combinedClickable(onLongClickLabel = manageLabel.takeIf { onManage != null }, onLongClick = onManage, onClick = onToggle)
            .semantics {
                if (onManage != null) customActions = listOf(CustomAccessibilityAction(manageLabel) { onManage(); true })
            }
            .padding(start = KEY_MARK),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                row.session.label,
                color = Colors.muted,
                fontSize = TextStyles.subhead,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            row.chip?.let {
                Spacer(Modifier.width(8.dp))
                StateChip(it)
            }
            if (detail != null) {
                Spacer(Modifier.width(8.dp))
                Text(detail, color = if (opening) Colors.accent else Colors.muted, fontSize = TextStyles.label, maxLines = 1)
            }
        }
        RoundButton(
            R.drawable.ic_add_circle,
            stringResource(R.string.menu_new_tab),
            onNewTab,
            tint = Colors.muted,
            size = 48.dp,
            enabled = row.fresh && !opening,
        )
        FoldChevron(expanded || row.view == null)
    }
}

/** The tabs of one session, on one card, hairlines between rows from the title's keyline. */
@Composable
private fun TabCard(
    hostId: String,
    row: HomeSession,
    state: PocketState,
    opening: Opening?,
    /** True for the session whose tab the pane beside the list is showing. */
    open: Boolean,
    /** Tells whether one report of a pane was seen, as the home's marks have it. */
    seen: SeenCheck,
    onOpen: (String) -> Unit,
    onManage: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(Colors.surface)) {
        row.tabs.forEachIndexed { index, window ->
            if (index > 0) {
                Box(Modifier.padding(start = KEY_TEXT).fillMaxWidth().height(1.dp).background(Colors.line))
            }
            // What is news; failing that, a done or failed report that was seen, said quietly.
            val fresh = tabAttention(window, state, seen)
            val attention = fresh ?: tabAttention(window, state)
            val focusedBlockId = window.focusedBlock()?.id
            val directory = focusedBlockId?.let { state.directories[it]?.displayPath }
            TabRow(
                title = row.view?.let { tabTitle(it, window, state) } ?: TabTitle(window.label),
                directory = directory,
                window = window,
                state = state,
                attention = attention,
                seen = fresh == null && attention != null,
                enabled = row.fresh,
                settled = row.settled,
                opening = opening?.blocks(Opening.Existing(hostId, row.session.id, window.id)) == true,
                open = open && window.id == state.view?.activeWindowId,
                onOpen = { onOpen(window.id) },
                onManage = { onManage(window.id) },
            )
        }
    }
}

/**
 * One tab row styled in Material 3 with Rex iOS's information density: stacked pane tile + live
 * badge on the left, primary title + inline muted working directory on one line, and an optional
 * compact attention/multi-pane subtitle only when relevant.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun TabRow(
    title: TabTitle,
    directory: String?,
    window: WindowInfo,
    state: PocketState,
    /** What the tab is doing: its most pressing report that is news, else a seen one (see [seen]); null if none. */
    attention: TabAttention?,
    /** True for a done or failed tab whose report was seen: no dot, its word quiet. */
    seen: Boolean,
    enabled: Boolean,
    settled: Boolean,
    opening: Boolean,
    /** True for the tab the pane beside the list is showing. */
    open: Boolean,
    onOpen: () -> Unit,
    /** Opens the tab's sheet: a long press, and TalkBack's action. */
    onManage: () -> Unit,
) {
    val selected = stringResource(R.string.state_selected)
    val manageLabel = stringResource(R.string.manage_actions_for, title.text)
    // The working directory rides beside the title when it says something the title does not.
    val inlinePath = directory?.takeIf { !title.fromDirectory && !title.text.contains(it) }
    val detail = tabDetail(window.blocks.size, attention, seen)
    val message = attention?.takeIf { !seen && (it.group == ActivityGroup.Waiting || it.group == ActivityGroup.Failed) }?.record?.msg?.let(::firstLine)
    val progress = tabProgress(window, state.progress)

    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .background(if (open) Colors.keyOn else Color.Transparent)
            .alpha(if (settled) 1f else 0.6f)
            .combinedClickable(
                enabled = enabled && !opening,
                role = Role.Button,
                onLongClickLabel = manageLabel,
                onLongClick = onManage,
                onClick = onOpen,
            )
            .semantics {
                if (open) stateDescription = selected
                customActions = listOf(CustomAccessibilityAction(manageLabel) { onManage(); true })
            }
            .padding(start = KEY_MARK, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            val surface = if (open) Colors.keyOn else Colors.surface
            TabPaneIcons(window, state, size = TILE, outline = surface)
            if (attention != null && !seen) {
                Dot(activityTint(attention.group), 8.dp, Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp), ring = surface)
            }
        }
        Spacer(Modifier.width(KEY_TEXT - KEY_MARK - TILE))
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SingleLineLabel(
                    title.text,
                    color = Colors.ink,
                    fontWeight = FontWeight.Medium,
                    keepPathEnd = title.fromDirectory,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (inlinePath != null) {
                    Spacer(Modifier.width(6.dp))
                    SingleLineLabel(
                        inlinePath,
                        color = Colors.muted,
                        fontSize = TextStyles.subhead,
                        keepPathEnd = true,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            if (detail.isNotEmpty()) {
                Text(
                    detail,
                    color = Colors.muted,
                    fontSize = TextStyles.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (message != null) {
                Text(
                    message,
                    color = Colors.muted,
                    fontSize = TextStyles.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(8.dp)).background(Colors.key)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            if (progress != null) ProgressLine(progress, Modifier.padding(top = 6.dp, end = 8.dp))
        }
        Glyph(R.drawable.ic_chevron_right, Colors.muted, size = 22.dp)
    }
}

/**
 * The end of the list: the way to add another computer, where the list runs out. It sits under the
 * hosts rather than in the settings, because adding one is a thing to do to this list.
 */
@Composable
private fun AddHostRow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(Radius.card)).background(Colors.surface)
            .clickable(role = Role.Button, onClick = onClick).padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(R.drawable.ic_add, Colors.accent, size = 24.dp)
        Spacer(Modifier.width(16.dp))
        Text(
            stringResource(R.string.action_add_host),
            color = Colors.accent,
            fontSize = TextStyles.subhead,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun EmptyTabs(text: String, canOpen: Boolean, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(Radius.card)).background(Colors.surface)
            .clickable(enabled = canOpen, role = Role.Button, onClick = onOpen)
            .padding(start = KEY_MARK, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Colors.muted, fontSize = TextStyles.subhead, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun NotFound(text: String, onReset: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = Colors.muted, fontSize = TextStyles.subhead, textAlign = TextAlign.Center)
        TextButton(onClick = onReset) {
            Text(stringResource(R.string.host_filter_reset), color = Colors.accent)
        }
    }
}

/**
 * Bottom floating controls inspired by Rex iOS in Material 3 style: a standalone circular Settings
 * button on the bottom-left, paired with a Search + Filter pill on the bottom-right.
 */
@Composable
private fun FloatingControls(
    hostFilterMode: HostFilterMode,
    onHostFilter: () -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val filtered = hostFilterMode != HostFilterMode.All
    val filterLabel = hostFilterLabel(hostFilterMode)
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = PAGE, vertical = 16.dp)) {
        RoundButton(
            R.drawable.ic_settings,
            stringResource(R.string.settings),
            onSettings,
            modifier = Modifier.align(Alignment.BottomStart).guideTarget(GuideSpot.HomeSettings).floating(),
            size = 56.dp,
            iconSize = 24.dp,
        )
        Row(
            Modifier.align(Alignment.BottomEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.floating(RoundedCornerShape(50)).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundButton(
                    R.drawable.ic_search,
                    stringResource(R.string.action_search),
                    onSearch,
                    modifier = Modifier.guideTarget(GuideSpot.HomeSearch),
                    size = 48.dp,
                    iconSize = 24.dp,
                )
                RoundButton(
                    R.drawable.ic_filter,
                    stringResource(R.string.host_filter_title),
                    onHostFilter,
                    modifier = Modifier.semantics { stateDescription = filterLabel },
                    tint = if (filtered) Colors.accent else Colors.ink,
                    plate = if (filtered) Colors.keyOn else null,
                    size = 48.dp,
                    iconSize = 24.dp,
                )
                RoundButton(
                    R.drawable.ic_more,
                    stringResource(R.string.home_menu),
                    onMenu,
                    size = 48.dp,
                    iconSize = 24.dp,
                )
            }
        }
    }
}

/** The platform's search bar: a 56 dp pill, back on the left, clear on the right. */
@Composable
private fun SearchBar(
    query: String,
    focus: FocusRequester,
    onQuery: (String) -> Unit,
    onClose: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = PAGE, vertical = 8.dp).height(56.dp)
            .clip(RoundedCornerShape(50)).background(Colors.surface).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundButton(R.drawable.ic_back, stringResource(R.string.action_back), onClose, size = 48.dp)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(stringResource(R.string.search_hint), color = Colors.muted, fontSize = TextStyles.body, maxLines = 1)
            }
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(color = Colors.ink, fontSize = TextStyles.body),
                cursorBrush = SolidColor(Colors.accent),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        if (query.isNotEmpty()) {
            RoundButton(R.drawable.ic_close, stringResource(R.string.action_clear), { onQuery("") }, tint = Colors.muted, size = 48.dp)
        }
    }
}

/** The tags of the first-run screen's routes, for the screen tests. */
internal const val EMPTY_ROUTE_SSH_TAG = "empty-route-ssh"
internal const val EMPTY_ROUTE_TAILNET_TAG = "empty-route-tailnet"
internal const val EMPTY_ROUTE_LOCAL_TAG = "empty-route-local"
internal const val EMPTY_COMMAND_TAG = "empty-command"

/** What the local network route asks the computer to run: Rex with a plaintext port, as the README says. */
internal const val LOCAL_START_COMMAND = "rex server start --extra-listen :7297 --allow-anonymous"

/**
 * The first run: no hosts yet. It names Rex and offers the three ways to reach it, each a short card
 * with its one next step - SSH, which opens no port; the tailnet, whose card it becomes once the
 * phone has joined; the local network, with the command to copy. Hosts saved elsewhere can still be
 * imported, under the routes.
 */
@Composable
private fun EmptyHome(
    tailnetBackend: TailnetBackend,
    tailnetExternal: Boolean,
    tailnetStage: TailnetStage,
    tailnetStatus: TailscaleStatus,
    onAdd: () -> Unit,
    onAddSsh: () -> Unit,
    onImport: () -> Unit,
    onJoinTailnet: () -> Unit,
    onTailnetDetails: () -> Unit,
    onTailnetConnect: () -> Unit,
    onSignIn: (String) -> Unit,
    onTailnetRetry: () -> Unit,
) {
    val context = LocalContext.current
    val copied = stringResource(R.string.toast_command_copied)
    Column(
        Modifier.fillMaxSize().background(Colors.bg).statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PAGE, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.home_no_hosts), color = Colors.ink, fontSize = TextStyles.display, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.home_no_hosts_body), color = Colors.muted, fontSize = TextStyles.subhead, lineHeight = labelLeading)
        Spacer(Modifier.height(4.dp))
        EmptyRoute(
            icon = R.drawable.ic_lock,
            title = stringResource(R.string.home_route_ssh),
            body = stringResource(R.string.home_route_ssh_body),
            tag = EMPTY_ROUTE_SSH_TAG,
        ) { RouteButton(stringResource(R.string.action_add_ssh_host), onClick = onAddSsh) }
        if (!tailnetExternal && tailnetStage != TailnetStage.Off) {
            // Joined: the tailnet's own card, which says where the node is and what to do next.
            TailnetStatusCard(
                backend = tailnetBackend,
                stage = tailnetStage,
                status = tailnetStatus,
                hostsNeedingTailnet = 0,
                onDetails = onTailnetDetails,
                onSignIn = onSignIn,
                onSettings = onJoinTailnet,
                onRetry = onTailnetRetry,
                onConnect = onTailnetConnect,
            )
        } else {
            EmptyRoute(
                icon = R.drawable.ic_tailnet,
                title = stringResource(R.string.home_route_tailnet),
                body = stringResource(R.string.home_route_tailnet_body),
                tag = EMPTY_ROUTE_TAILNET_TAG,
            ) { RouteButton(stringResource(R.string.action_join_tailnet), onClick = onJoinTailnet) }
        }
        EmptyRoute(
            icon = R.drawable.ic_host,
            title = stringResource(R.string.home_route_local),
            body = stringResource(R.string.home_route_local_body),
            tag = EMPTY_ROUTE_LOCAL_TAG,
        ) {
            val copyLabel = stringResource(R.string.action_copy_command)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Colors.bg)
                    .clickable(onClickLabel = copyLabel, role = Role.Button) {
                        clipboardSet(context, LOCAL_START_COMMAND)
                        toast(context, copied)
                    }
                    .testTag(EMPTY_COMMAND_TAG)
                    .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    LOCAL_START_COMMAND,
                    color = Colors.ink,
                    fontSize = TextStyles.label,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = labelLeading,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Glyph(R.drawable.ic_copy, Colors.muted, size = 20.dp)
            }
            RouteButton(stringResource(R.string.action_add_host), Modifier.guideTarget(GuideSpot.HomeAddHost), onClick = onAdd)
        }
        Spacer(Modifier.height(4.dp))
        SecondaryButton(stringResource(R.string.import_hosts_title), Modifier.guideTarget(GuideSpot.HomeImportHosts), icon = R.drawable.ic_host, onClick = onImport)
    }
}

@Composable
private fun EmptyRoute(icon: Int, title: String, body: String, tag: String, actions: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(Colors.surface)
            .testTag(tag).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(icon, Colors.muted, size = 20.dp)
            Spacer(Modifier.width(12.dp))
            Text(title, color = Colors.ink, fontSize = TextStyles.body, fontWeight = FontWeight.SemiBold)
        }
        Text(body, color = Colors.muted, fontSize = TextStyles.label, lineHeight = labelLeading)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            actions()
        }
    }
}

@Composable
private fun RouteButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = modifier) { Text(label, color = Colors.accent, fontWeight = FontWeight.SemiBold) }
}

/**
 * The LazyColumn key of a session row. A key names an item, so it carries the host too: one
 * server can be saved as two hosts, and both rows list the same session IDs.
 */
internal fun sessionRowKey(hostId: String, sessionId: String): String = "session-$hostId-$sessionId"

/** The LazyColumn key of the tabs under a session row, unique for the same reason. */
internal fun tabsRowKey(hostId: String, sessionId: String): String = "tabs-$hostId-$sessionId"
