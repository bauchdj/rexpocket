package me.leaver.rexpocket.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import me.leaver.rexpocket.core.AppLockState
import me.leaver.rexpocket.core.ClientInfo
import me.leaver.rexpocket.core.CtrlCKey
import me.leaver.rexpocket.core.Endpoint
import me.leaver.rexpocket.core.FileUpload
import me.leaver.rexpocket.core.GestureSettings
import me.leaver.rexpocket.core.KeyArrangement
import me.leaver.rexpocket.core.KeyBarMode
import me.leaver.rexpocket.core.ScreenPrefs
import me.leaver.rexpocket.R
import me.leaver.rexpocket.alerts.AlertTarget
import me.leaver.rexpocket.alerts.Alerts
import me.leaver.rexpocket.core.AlertPrefs
import me.leaver.rexpocket.core.Appearance
import me.leaver.rexpocket.core.BackgroundHosts
import me.leaver.rexpocket.core.BackgroundKeep
import me.leaver.rexpocket.core.HostLink
import me.leaver.rexpocket.core.NotReadyException
import me.leaver.rexpocket.core.ConnectProgress
import me.leaver.rexpocket.core.LaunchTemplate
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.PocketSession
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.mergeMarks
import me.leaver.rexpocket.core.seenMark
import me.leaver.rexpocket.core.Problem
import me.leaver.rexpocket.core.PromptReply
import me.leaver.rexpocket.core.SecurityPrefs
import me.leaver.rexpocket.core.SshCredentials
import me.leaver.rexpocket.core.SshSettings
import me.leaver.rexpocket.core.SshTunnel
import me.leaver.rexpocket.core.PromptAnswer
import me.leaver.rexpocket.core.QuickReplies
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.TailnetPath
import me.leaver.rexpocket.core.TailnetStage
import me.leaver.rexpocket.core.TailscaleMode
import me.leaver.rexpocket.core.TextScale
import me.leaver.rexpocket.core.Trouble
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import me.leaver.rexpocket.core.TerminalColors
import me.leaver.rexpocket.core.TerminalFeed
import me.leaver.rexpocket.core.UpdateChannel
import me.leaver.rexpocket.core.UploadPhase
import me.leaver.rexpocket.core.toProblem
import me.leaver.rexpocket.data.CachedHome
import me.leaver.rexpocket.data.ClipboardReadPolicy
import me.leaver.rexpocket.data.LaunchTemplateStore
import me.leaver.rexpocket.data.DesignMode
import me.leaver.rexpocket.data.TerminalThemePreset
import me.leaver.rexpocket.data.HostStore
import me.leaver.rexpocket.data.SavedHost
import me.leaver.rexpocket.data.HomeMarks
import me.leaver.rexpocket.data.TailscaleSettings
import me.leaver.rexpocket.data.TextSize
import me.leaver.rexpocket.diagnostics.Diagnostics
import me.leaver.rexpocket.net.TailscaleStatus
import me.leaver.rexpocket.terminal.ClipboardReadDecision
import me.leaver.rexpocket.terminal.ClipboardReadGate
import me.leaver.rexpocket.terminal.ClipboardReadScope
import me.leaver.rexpocket.update.InstallResult
import me.leaver.rexpocket.update.UpdateState
import me.leaver.rexpocket.update.Updater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import me.leaver.rexpocket.core.TailnetPolicy
import kotlinx.coroutines.withContext

// One control connection per monitored host; terminal selection is independent of monitoring.

/** What the session list is waiting on: one of its rows, or a session still being created. */
sealed interface Opening {
    val hostId: String
    val sessionId: String? get() = null

    /** A create may already be at Rex; cancelling its caller cannot undo it. */
    val isCreate: Boolean get() = this !is Existing

    data class Existing(
        override val hostId: String,
        override val sessionId: String,
        val windowId: String? = null,
        val blockId: String? = null,
    ) : Opening
    data class NewTab(override val hostId: String, override val sessionId: String) : Opening
    data class New(override val hostId: String) : Opening

    // Host IDs are part of the target: identical session/tab IDs on two hosts are distinct opens.
    fun blocks(next: Opening): Boolean = isCreate || this == next
}

/** One pane of the session the user opened, offered before the terminal appears. */
sealed interface Route {
    data object Home : Route
    data object Term : Route
}

/** Captured from the rendered terminal, not reconstructed from a late callback. */
data class TerminalTarget(val hostId: String, val sessionId: String, val blockId: String)

/** Pending confirmation shown when a remote program asks to read the device clipboard. */
data class ClipboardReadPrompt(val scope: ClipboardReadScope, val label: String)

data class TerminalUi(
    val route: Route = Route.Home,
    val hostId: String? = null,
    val epoch: Long = 0,
    val pocket: PocketState = PocketState(),
    val pane: Pair<String, String>? = null,
)

/** A tailnet just left: what its Rejoin needs to join it again and bring its hosts back. */
data class TailnetLeft(
    val name: String,
    val settings: TailscaleSettings,
    /** The hosts that were connected through it and disconnected with it. */
    val hosts: List<SavedHost>,
    val forgotSignIn: Boolean,
)

/** Something the home is asked to show from outside it; see [RexViewModel.homeRequest]. */
sealed interface HomeRequest {
    data object TailnetPage : HomeRequest

    data object ConfirmTailnetOff : HomeRequest
}

class RexViewModel(app: Application) : AndroidViewModel(app) {
    private val connections = Connections.of(app)
    private val store = connections.store
    private val updater = Updater(app)

    /** The newer build the app found, from the check through to the downloaded APK. */
    val update: StateFlow<UpdateState> = updater.state

    /** Which builds the updater offers: finished ones only, or the newest published as well. */
    val updateChannel: StateFlow<UpdateChannel> = updater.channel
    private var updateJob: Job? = null
    val hosts = MutableStateFlow(store.list())

    /** The networks this build can join, for the dialog to offer; one means there is nothing to choose. */
    val tailnetBackends: List<TailnetBackend> get() = connections.tailnetBackends
    val tailscale = connections.tailscale
    val tailscaleStatus: StateFlow<TailscaleStatus> = connections.tailscaleStatus
    val hostStates: StateFlow<Map<String, PocketState>> = connections.states
    val tailnetPaths: StateFlow<Map<String, TailnetPath>> = connections.paths
    val hostTester = HostTester(viewModelScope) { host -> connections.checkRoute(host) }

    /** Where the built-in node is on its way to the network; see [Connections.tailnetStage]. */
    val tailnetStage: StateFlow<TailnetStage> = connections.tailnetStage

    /** How far each host still on its way to a live connection has come, by host id. */
    val connectProgress: StateFlow<Map<String, ConnectProgress>> = connections.progress

    /** Which done and failed panes were seen, by host and pane: on this phone, from the home, or at a desk. */
    val seenMarks: StateFlow<Map<String, String>> = connections.marks.seen

    /**
     * Marks [blockIds] of [hostId] seen, for the reports they have now; returns the marks they had
     * before, for an Undo.
     */
    fun markSeen(hostId: String, blockIds: Collection<String>): Map<String, String?> {
        val st = hostStates.value[hostId] ?: return emptyMap()
        // Every report each pane has now; the marks it had stay, kept to the reports still there.
        val marks = blockIds.mapNotNull { block ->
            val records = st.records[block] ?: return@mapNotNull null
            val key = HomeMarks.key(hostId, block)
            mergeMarks(seenMarks.value[key], seenMark(records), records)?.let { key to it }
        }.toMap()
        val before = marks.keys.associateWith { seenMarks.value[it] }
        connections.marks.mark(marks)
        // Seen is seen: a notification about it has done its job.
        for (block in blockIds) Alerts.settle(getApplication(), hostId, block)
        return before
    }

    /** Puts the seen marks back as [previous] had them: Mark as seen's Undo. */
    fun restoreSeen(previous: Map<String, String?>) = connections.marks.restore(previous)

    /** The home's filter: All, Activity, Needs you or Running, kept for the next start. */
    val homeFilter = MutableStateFlow(HomeFilter.of(connections.marks.filter()))

    /** The Activity view's arrangement and Include idle, kept for the next start. */
    val activityPrefs = MutableStateFlow(ActivityPrefs(connections.marks.activityBySession(), connections.marks.activityIncludeIdle()))

    fun setActivityPrefs(prefs: ActivityPrefs) {
        connections.marks.setActivity(prefs.bySession, prefs.includeIdle)
        activityPrefs.value = prefs
    }

    fun setHomeFilter(filter: HomeFilter) {
        connections.marks.setFilter(filter.name)
        homeFilter.value = filter
    }

    private val templateStore = LaunchTemplateStore(app)

    /** Each host's launch templates, by host id, in the person's order. */
    val launchTemplates = MutableStateFlow(templateStore.all())

    fun setLaunchTemplates(hostId: String, next: List<LaunchTemplate>) {
        templateStore.set(hostId, next)
        launchTemplates.value = (launchTemplates.value - hostId) + (if (next.isEmpty()) emptyMap() else mapOf(hostId to next))
    }

    private val _selectedHostId = MutableStateFlow<String?>(null)
    private val selectedConnection: HostConnection? get() = connections[_selectedHostId.value]
    val host: SavedHost? get() = selectedConnection?.target
    private val session: PocketSession? get() = selectedConnection?.session

    // Invalidated before changing the visible terminal, including callbacks from disposed views.
    private val _terminalEpoch = MutableStateFlow(0L)
    // Each retirement is registered under the host whose terminal it lets go, as it is queued: a screen
    // opened later for that host waits for it, whichever host this screen has moved on to by then.
    private val terminalCoordinator = TerminalCoordinator(
        viewModelScope, CoroutineScope(teardown.coroutineContext + Dispatchers.Main.immediate),
    ) { retirement -> _selectedHostId.value?.let { connections.retirements.add(it, retirement) } }
    private val terminalStreamActive = MutableStateFlow(true)
    private var backgroundReleaseJob: Job? = null
    private var openingJob: Job? = null
    private var displayedPane: Pair<String, String>? = null
    private var restored = false

    fun probeTailnetPath(hostId: String) = connections.probeTailnetPath(hostId)

    private fun publish(c: HostConnection, state: PocketState) {
        if (connections.publish(c, state) && _selectedHostId.value == c.target.id) show(state)
    }

    /** What the selected host's state does to the screen. */
    private fun show(state: PocketState) {
        val pane = shownPane(state)
        // Treat a new concrete pane on the same host as a new interaction generation.
        // A temporarily missing view during reconnect is not a navigation event.
        if (route.value == Route.Term && pane != null && displayedPane != pane) {
            _terminalEpoch.value += 1
            displayedPane = pane
            queueTerminalCleanup()
            clearUpload()
        }
        _pocket.value = state
        syncTerminalUi()
    }

    private fun updateWatchNotification() = connections.updateWatchNotification()

    private val route = MutableStateFlow<Route>(Route.Home)
    private val _pocket = MutableStateFlow(PocketState())
    private val pocket: StateFlow<PocketState> = _pocket
    private val _terminalUi = MutableStateFlow(TerminalUi())
    val terminalUi: StateFlow<TerminalUi> = _terminalUi

    private fun syncTerminalUi() {
        _terminalUi.value = TerminalUi(route.value, _selectedHostId.value, _terminalEpoch.value, _pocket.value, displayedPane)
        connections.shownHost.value = _selectedHostId.value.takeIf { route.value == Route.Term }
    }
    val fontScale = MutableStateFlow(store.fontScale())

    /** Each tab's own text size while the app runs; [fontScale] is the default. */
    val textSizes = TabTextSizeState()

    private val terminalPrefs = app.getSharedPreferences(TERMINAL_PREFS, android.content.Context.MODE_PRIVATE)

    /** True until the terminal's one-time pinch hint has been dismissed, or a size changed. */
    val pinchHint = MutableStateFlow(!terminalPrefs.getBoolean(KEY_PINCH_HINT_SEEN, false))

    fun pinchHintSeen() {
        if (!pinchHint.value) return
        pinchHint.value = false
        terminalPrefs.edit().putBoolean(KEY_PINCH_HINT_SEEN, true).apply()
    }

    private val fontController = TerminalFontController(app, store, viewModelScope)
    val terminalTypeface = fontController.terminalTypeface
    internal val terminalFont = fontController.terminalFont

    internal fun clearTerminalFontError() = fontController.clearError()
    internal fun selectTerminalFont(id: String) = fontController.select(id)
    internal fun importTerminalFont(uri: Uri) = fontController.import(uri)
    internal fun removeTerminalFont(id: String) = fontController.remove(id)

    /** The file going to the shown pane right now, if any: the terminal shows it in a pill. */
    private val uploadController = UploadController(
        app = app,
        scope = viewModelScope,
        teardown = teardown,
        isCurrentTerminal = ::isCurrentTerminal,
        isCurrentTarget = ::isCurrentTarget,
        currentHostId = { _selectedHostId.value },
        currentSession = { session },
        currentDisplayedPane = { displayedPane },
    )
    val upload: StateFlow<UploadStatus?> = uploadController.upload

    /** Background alerts: on, the app stays connected while it is away and says when a program needs you. */
    val alerts: StateFlow<Boolean> = Alerts.enabled

    /** Opt-in: also raise a background alert when an actively working pane enters done or idle. */
    val alertOnFinished = connections.alertOnFinished

    /** Which kinds of alert are on. */
    val alertPrefs = connections.alertPrefs

    /** The person's quick replies, in their order: a notification's Reply, the palette and Reply's dialog offer them. */
    val quickReplies: StateFlow<QuickReplies> = connections.quickReplies

    fun setQuickReplies(replies: QuickReplies) {
        connections.quickReplyStore.set(replies)
        connections.quickReplies.value = replies
    }

    /** The prompt composer's drafts, by host and pane, and its Return after, by host, kept. */
    val drafts = PromptDrafts(app.getSharedPreferences("terminal", android.content.Context.MODE_PRIVATE))

    private val _homeNotices = MutableSharedFlow<HomeNotice>(extraBufferCapacity = 8)

    /** What the home says in a snackbar of its own accord. */
    val homeNotices: SharedFlow<HomeNotice> = _homeNotices

    /** A Needs you row's Reply: [text] pasted into the pane of [hostId], then Return when [enter]. */
    fun reply(hostId: String, sessionId: String, blockId: String, text: String, enter: Boolean = true) {
        val s = connections[hostId]?.session ?: return
        viewModelScope.launch {
            // Answered: its notification has done its job.
            if (s.replyTo(sessionId, blockId, text, enter)) Alerts.settle(getApplication(), hostId, blockId)
        }
    }

    /** A Needs you row's Interrupt: Ctrl+C to the pane, on its host's connection. */
    fun interrupt(hostId: String, sessionId: String, blockId: String) {
        val s = connections[hostId]?.session ?: return
        viewModelScope.launch {
            if (s.interrupt(sessionId, blockId)) Alerts.settle(getApplication(), hostId, blockId)
        }
    }

    /**
     * A Needs you row's Approve or Deny, for the prompt [stamp] names. When the pane asks something
     * else by now, nothing is sent and the home says so, then opens the pane to show what it asks.
     */
    fun answerPrompt(hostId: String, sessionId: String, windowId: String, blockId: String, stamp: String, approve: Boolean) {
        val s = connections[hostId]?.session ?: return
        viewModelScope.launch {
            when (s.answerPrompt(sessionId, blockId, stamp, approve)) {
                PromptAnswer.Sent -> Alerts.settle(getApplication(), hostId, blockId)
                PromptAnswer.Changed -> _homeNotices.tryEmit(HomeNotice.PromptChanged(hostId, sessionId, windowId, blockId))
                PromptAnswer.NotSent -> _homeNotices.tryEmit(HomeNotice.NotAnswered)
            }
        }
    }

    /** What each host does while the app is away; see [BackgroundHosts]. */
    val background: StateFlow<BackgroundHosts> = connections.background

    fun setBackground(hostId: String, keep: BackgroundKeep) = connections.setBackground(hostId, keep)

    /** Mutes or unmutes tab [windowId] of [hostId]: its panes alert no more while muted. */
    fun muteTab(hostId: String, windowId: String, muted: Boolean) = connections.muteTab(hostId, windowId, muted)

    val designMode = MutableStateFlow(store.designMode())

    fun setDesignMode(mode: DesignMode) {
        store.setDesignMode(mode)
        designMode.value = mode
    }

    val textSize = MutableStateFlow(store.textSize())

    fun setTextSize(size: TextSize) {
        store.setTextSize(size)
        textSize.value = size
    }

    val terminalThemePreset = MutableStateFlow(store.terminalThemePreset())

    fun setTerminalThemePreset(preset: TerminalThemePreset) {
        store.setTerminalThemePreset(preset)
        terminalThemePreset.value = preset
    }

    val terminalColors = MutableStateFlow(store.terminalColors())

    fun setTerminalColors(colors: TerminalColors) {
        store.setTerminalColors(colors)
        terminalColors.value = colors
    }

    val clipboardReadPolicy = MutableStateFlow(store.clipboardReadPolicy())
    private val clipboardReadGate = ClipboardReadGate()
    private val _clipboardReadPrompt = MutableStateFlow<ClipboardReadPrompt?>(null)
    val clipboardReadPrompt: StateFlow<ClipboardReadPrompt?> = _clipboardReadPrompt

    fun setClipboardReadPolicy(policy: ClipboardReadPolicy) {
        store.setClipboardReadPolicy(policy)
        clipboardReadPolicy.value = policy
        clipboardReadGate.clearAll()
        _clipboardReadPrompt.value = null
    }

    /** Evaluates an OSC 52 / 5522 clipboard read request; safe to call from the emulator worker thread. */
    fun requestClipboardRead(hostId: String, sessionId: String, label: String): Boolean {
        val scope = ClipboardReadScope(hostId, sessionId)
        return when (clipboardReadGate.evaluate(scope, clipboardReadPolicy.value)) {
            ClipboardReadDecision.Allow -> true
            ClipboardReadDecision.Deny -> false
            ClipboardReadDecision.Prompt -> {
                _clipboardReadPrompt.value = ClipboardReadPrompt(scope, label)
                false
            }
        }
    }

    fun allowClipboardReadForSession(scope: ClipboardReadScope) {
        clipboardReadGate.allowForSession(scope)
        if (_clipboardReadPrompt.value?.scope == scope) _clipboardReadPrompt.value = null
    }

    fun denyClipboardReadForSession(scope: ClipboardReadScope) {
        clipboardReadGate.denyForSession(scope)
        if (_clipboardReadPrompt.value?.scope == scope) _clipboardReadPrompt.value = null
    }

    /** When the key bar is drawn: always, unless the person chose otherwise. */
    val keyBarMode = MutableStateFlow(store.keyBarMode())

    /** Whether a keyboard on the desk hides the key bar. */
    val keyBarDeskHides = MutableStateFlow(store.keyBarDeskHides())
    val reopenLastTab = MutableStateFlow(store.reopenLastTab())
    val voiceTyping = MutableStateFlow(store.voiceTyping())
    val autocorrect = MutableStateFlow(store.autocorrect())

    /** The terminal screen's choices: the top bar, full-screen programs, the pane's edges. */
    val screenPrefs = MutableStateFlow(store.screenPrefs())
    val keyArrangement = MutableStateFlow(store.keyArrangement())
    val keyBarCtrlC = MutableStateFlow(store.keyBarCtrlC())
    val gestures = MutableStateFlow(store.gestures())
    private var foreground = true
    val tailnetError: StateFlow<String?> = connections.tailnetError

    /** The joined tailnet's settings, and whether its node can keep accounts now. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val tailnetAccounts: Flow<Pair<TailscaleSettings, Boolean>> =
        connections.tailscale.flatMapLatest { settings -> connections.keepsAccounts(settings.backend).map { settings to it } }

    /** What the joined tailnet's sheet and settings say about its use. */
    val tailnetUsage: StateFlow<TailnetUsage> = combine(
        combine(tailnetAccounts, connections.profiles, ::Pair),
        connections.control.policies, connections.control.runs, connections.states, hosts,
    ) { (joined, profiles), policies, runs, states, saved ->
        val (tailscale, keepsAccounts) = joined
        val id = tailscale.backend.storageKey
        val account = profiles.activeOf(tailscale.backend).id
        TailnetUsage(
            policy = policies.of(account),
            off = policies.isOff(account),
            running = runs[id]?.running == true,
            lingerUntil = runs[id]?.lingerUntil,
            hosts = saved.filter { it.id in states && connections.tailnetOf(it) == id },
            accounts = if (tailscale.backend.accounts && keepsAccounts) profiles.of(tailscale.backend) else emptyList(),
            account = account,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, TailnetUsage())

    /** Switches made by connecting a host on another account, for the home's snackbar and its Undo. */
    val accountSwitches: SharedFlow<AccountSwitch> = connections.accountSwitches

    /** The session being opened or created from the list, shown as busy until it is on screen. */
    private val _opening = MutableStateFlow<Opening?>(null)
    val opening: StateFlow<Opening?> = _opening

    private val screen = object : ConnectionScreen {
        override fun release(hostId: String) = this@RexViewModel.release(hostId)
    }

    init {
        fontController.restore()
        connections.attach(screen)
        // The selected host's state, however it changed, is what the screen shows.
        viewModelScope.launch {
            connections.states.collect { all ->
                val state = _selectedHostId.value?.let { all[it] } ?: return@collect
                show(state)
                if (route.value == Route.Term && shouldLeaveTerminal(state)) showHome()
            }
        }
        // The pane the phone shows in a session is where opening that session goes back to.
        viewModelScope.launch {
            combine(connections.states, route, _selectedHostId) { all, r, selected ->
                val state = selected?.let { all[it] }
                val pane = if (r == Route.Term && state != null) shownPane(state) else null
                if (selected != null && state != null && pane != null) {
                    Triple(selected, pane, state.sessions.map { it.id })
                } else {
                    null
                }
            }.distinctUntilChanged { a, b -> a?.first == b?.first && a?.second == b?.second }
                .filterNotNull().collect { (hostId, pane, alive) ->
                    store.setLastSession(hostId, pane.first)
                    store.setLastPane(hostId, pane.first, pane.second, alive)
                }
        }
        // The report a bug report needs follows the connection: which phase it reached, and why it
        // stopped. Recorded here rather than at each call, so no path can forget to say so. Each
        // flow gets its own coroutine: collecting one never ends, so a second collect after it in
        // the same coroutine would never run.
        viewModelScope.launch {
            pocket.map { it.phase to it.problem }.distinctUntilChanged().collect { (phase, problem) ->
                Diagnostics.event(CONN_TAG, "phase $phase" + (problem?.let { " · ${it.describe()}" } ?: ""))
                // How long an app switch costs the person: from the screen coming back to a live link.
                if (phase == Phase.Live && returnedAt != 0L) {
                    val took = SystemClock.elapsedRealtime() - returnedAt
                    lastReturn = "live ${took}ms after coming back"
                    Diagnostics.event(CONN_TAG, "live ${took}ms after returning")
                    returnedAt = 0L
                }
            }
        }
        // An action that failed while the connection was fine: the pane could not be renamed, a
        // file did not go - the sort of thing that is invisible in a report otherwise.
        viewModelScope.launch {
            pocket.mapNotNull { it.notice }.distinctUntilChanged().collect { notice ->
                Diagnostics.event(CONN_TAG, "action failed: ${notice.problem.describe()}")
            }
        }
        viewModelScope.launch {
            upload.map { it?.let { file -> "${file.phase} ${file.sent}/${file.total}" } }
                .distinctUntilChanged()
                .collect { state -> Diagnostics.event(CONN_TAG, "upload ${state ?: "done"}") }
        }
    }

    /**
     * Turns background alerts on or off. Called from the settings screen, which is on screen: Android
     * only lets an app start its foreground service while the person can see it.
     */
    fun setKeyBarMode(mode: KeyBarMode) {
        keyBarMode.value = mode
        store.setKeyBarMode(mode)
    }

    fun setKeyBarDeskHides(on: Boolean) {
        keyBarDeskHides.value = on
        store.setKeyBarDeskHides(on)
    }

    fun setReopenLastTab(on: Boolean) {
        reopenLastTab.value = on
        store.setReopenLastTab(on)
    }

    fun setVoiceTyping(on: Boolean) {
        store.setVoiceTyping(on)
        voiceTyping.value = on
    }

    fun setAutocorrect(on: Boolean) {
        store.setAutocorrect(on)
        autocorrect.value = on
    }

    fun setScreenPrefs(screen: ScreenPrefs) {
        store.setScreenPrefs(screen)
        screenPrefs.value = screen
    }

    fun setKeyArrangement(arrangement: KeyArrangement) {
        store.setKeyArrangement(arrangement)
        keyArrangement.value = arrangement
    }

    fun setKeyBarCtrlC(choice: CtrlCKey) {
        store.setKeyBarCtrlC(choice)
        keyBarCtrlC.value = choice
    }

    fun setGestures(settings: GestureSettings) {
        store.setGestures(settings)
        gestures.value = settings
    }

    /** Settings › Security: the app lock and the screenshot block, both off until turned on. */
    val security = MutableStateFlow(store.security())

    /** Whether the app is locked now; see [AppLockState]. Kept here, so a rebuilt screen stays locked. */
    private val lockState = AppLockState(security.value)
    private val _locked = MutableStateFlow(lockState.locked)
    val locked: StateFlow<Boolean> = _locked

    fun setSecurity(next: SecurityPrefs) {
        Diagnostics.event(CONN_TAG, "security: lock ${if (next.lock) "on" else "off"}, screenshots ${if (next.blockScreenshots) "blocked" else "allowed"}")
        store.setSecurity(next)
        security.value = next
        lockState.update(next)
        _locked.value = lockState.locked
    }

    /**
     * The app left the screen, or came back to it ([MainActivity]'s stop and start). Timed on the
     * monotonic clock, so setting the phone's clock cannot lengthen or skip the wait.
     */
    fun lockAway(now: Long = SystemClock.elapsedRealtime()) = lockState.away(now)

    fun lockBack(now: Long = SystemClock.elapsedRealtime()) {
        lockState.back(now)
        _locked.value = lockState.locked
    }

    /** The phone's prompt went up: leaving for its PIN screen is not leaving the app. */
    fun lockAsking() = lockState.ask()

    /** The phone's prompt came down without confirming the person: still locked. */
    fun lockNotConfirmed() = lockState.notConfirmed()

    /** The phone confirmed the person: the lock screen goes. */
    fun unlocked() {
        Diagnostics.event(CONN_TAG, "app unlocked")
        lockState.unlocked()
        _locked.value = false
    }

    fun resizeTerminalOnKeyboard(hostId: String, sessionId: String, paneId: String): Boolean =
        store.resizeTerminalOnKeyboard(hostId, sessionId, paneId)

    fun setResizeTerminalOnKeyboard(hostId: String, sessionId: String, paneId: String, enabled: Boolean) {
        store.setResizeTerminalOnKeyboard(hostId, sessionId, paneId, enabled)
    }

    fun setAlerts(on: Boolean) {
        Alerts.enabled.value = on
        if (on) updateWatchNotification()
    }

    fun setAlertOnFinished(on: Boolean) {
        store.setAlertOnFinished(on)
        alertOnFinished.value = on
    }

    fun setAlertPrefs(prefs: AlertPrefs) {
        store.setAlertPrefs(prefs)
        alertPrefs.value = prefs
    }

    override fun onCleared() {
        // The pane goes back to the desktop's size; viewModelScope is already cancelled here.
        // The session stays with the process when alerts are on: the next screen waits for the pane to be let go.
        _selectedHostId.value?.let { release(it) }
        connections.detach(screen)
        super.onCleared()
    }

    /**
     * Joins the tailnet under [hostname] (blank means the device's own name). The node starts here,
     * not on the first connect, so the app can hand out the login link while the user is looking
     * at the Tailscale row; a node that is already logged in just comes back up. [controlUrl] is
     * Tailscale's, [managementUrl] Netbird's. A Netbird node that has not joined yet needs its
     * [setupKey]; the key is used once and never stored.
     */
    fun joinTailnet(
        backend: TailnetBackend,
        hostname: String,
        controlUrl: String = "",
        managementUrl: String = "",
        setupKey: String = "",
    ) {
        Diagnostics.event(CONN_TAG, "joining the tailnet as ${hostname.trim().ifBlank { "default" }}")
        val previous = tailscale.value
        store.setTailscale(TailscaleSettings(
            mode = TailscaleMode.BuiltIn, enabled = true, hostname = hostname.trim(), controlUrl = controlUrl,
            backend = backend, managementUrl = managementUrl,
        ))
        val next = connections.storedTailscale()
        val changed = next != previous
        tailscale.value = next
        connections.joinTailnet(setupKey)
        if (changed || connections.values.any { it.state.problem?.trouble == Trouble.TailnetNotJoined }) {
            reconnectTailnetHosts()
        }
    }

    /** Starts the joined node again after its start failed: the home screen's Try again. */
    fun restartTailnet() {
        val current = tailscale.value
        if (current.mode != TailscaleMode.BuiltIn || !current.enabled) return
        Diagnostics.event(CONN_TAG, "restarting the tailnet")
        connections.restartTailnet()
        // The hosts that failed for want of the node connect again once it is up.
        connections.values.filter { it.state.problem?.trouble == Trouble.Tailnet }.map { it.target }.forEach(::restartConnection)
    }

    /** Stops the built-in node and starts it again: the tailnet sheet's Restart. */
    fun restartTailnetNode() {
        val current = tailscale.value
        if (current.mode != TailscaleMode.BuiltIn || !current.enabled) return
        connections.restartTailnet("by hand")
    }

    /** Connects the joined tailnet by hand, and [hosts] with it; it stays as its choices say from then on. */
    fun connectTailnet(hosts: List<SavedHost> = emptyList()) {
        connections.connectTailnet(connections.currentTailnet, hosts)
        updateWatchNotification()
    }

    /**
     * Disconnects the joined tailnet by hand, and the hosts connected through it, which it gives
     * back for the snackbar's Reconnect. It stays off until it, or a host on it, is connected again.
     */
    fun disconnectTailnet(): List<SavedHost> {
        val dropped = connections.disconnectTailnet(connections.currentTailnet)
        if (dropped.any { it.id == store.lastHost() }) store.setLastHost(null, terminalOpen = false)
        updateWatchNotification()
        return dropped
    }

    /** Sets how the joined tailnet is kept: while open or when needed, the linger, away, and its alerts. */
    fun setTailnetPolicy(policy: TailnetPolicy) {
        connections.control.setPolicy(connections.currentTailnet, policy)
    }

    /** Runs account [id] on the joined tailnet: the hosts connected through it reconnect on it. */
    fun switchTailnetAccount(id: String) {
        connections.switchAccount(id)
        updateWatchNotification()
    }

    /** Adds an account to the joined tailnet and runs it: its node starts empty and asks for a sign-in. */
    fun addTailnetAccount(name: String) {
        connections.addAccount(tailscale.value.backend, name)
        updateWatchNotification()
    }

    fun renameTailnetAccount(id: String, name: String) = connections.renameAccount(id, name)

    /** Removes account [id]; the hosts that named it follow the account in use from then on. */
    fun removeTailnetAccount(id: String) {
        connections.removeAccount(id)
        hosts.value = store.list()
    }

    /** The saved hosts that name account [id]. */
    fun hostsNamingAccount(id: String): List<SavedHost> = connections.hostsNaming(id)

    /** A switch's Undo: the account it ran before, and the hosts that went with the switch. */
    fun undoAccountSwitch(switch: AccountSwitch) {
        connections.undoAccountSwitch(switch)
        updateWatchNotification()
    }

    /** What the home is asked to show from outside it: a tile's long press or tap; see [HomeRequest]. */
    val homeRequest = MutableStateFlow<HomeRequest?>(null)

    /** Opens the tailnet's sheet over whatever is showing: a tile's long press, or its tap when a sign-in is needed. */
    fun openTailnetPage() {
        homeRequest.value = HomeRequest.TailnetPage
    }

    /** Asks whether to disconnect the tailnet, naming the hosts connected through it: a tile's tap. */
    fun askTailnetOff() {
        homeRequest.value = HomeRequest.ConfirmTailnetOff
    }

    /**
     * Switches to the phone's own Tailscale app: stops the built-in node and dials tailnet hosts
     * over the system network instead. Reconnects the open host when it is on a tailnet.
     */
    fun useExternalTailscale() {
        Diagnostics.event(CONN_TAG, "switching to external Tailscale")
        val previous = tailscale.value
        store.setTailscale(previous.copy(mode = TailscaleMode.External, enabled = false))
        tailscale.value = connections.storedTailscale()
        if (previous.mode != TailscaleMode.External) reconnectTailnetHosts()
    }

    /**
     * Leaves the tailnet: the hosts connected through it disconnect, the node stops, and its login
     * stays in the app for the next join; with [forgetSignIn], the login of the account in use is
     * deleted too, so joining again asks for a sign-in. The home says so, with Rejoin.
     */
    fun leaveTailnet(forgetSignIn: Boolean = false): TailnetLeft {
        Diagnostics.event(CONN_TAG, "leaving the tailnet${if (forgetSignIn) " and forgetting its sign-in" else ""}")
        val current = tailscale.value
        val dropped = connections.hostsOn(connections.currentTailnet)
        dropped.forEach { connections.disconnect(it.id) }
        if (dropped.any { it.id == store.lastHost() }) store.setLastHost(null, terminalOpen = false)
        store.setTailscale(current.copy(mode = TailscaleMode.BuiltIn, enabled = false))
        tailscale.value = connections.storedTailscale()
        // Not joined any more: the plan stops the node, and the login goes once it has.
        if (forgetSignIn) connections.forgetSignIn(current.backend)
        reconnectTailnetHosts()
        return TailnetLeft(current.backend.displayName, current, dropped, forgetSignIn)
    }

    /** The left tailnet's Rejoin: joined again with the settings it had, and its hosts back. */
    fun rejoinTailnet(left: TailnetLeft) {
        val s = left.settings
        joinTailnet(s.backend, s.hostname, s.controlUrl, s.managementUrl)
        left.hosts.forEach(::connect)
    }

    private fun reconnectTailnetHosts() {
        val targets = connections.values.map { it.target }.filter { it.viaTailscale }
        targets.forEach(::restartConnection)
        updateWatchNotification()
    }

    /** [host] with its SSH secrets opened from the keystore: for its dialog, one host at a time. */
    fun hostWithSecrets(host: SavedHost): SavedHost = store.withSecrets(host)

    fun saveHost(host: SavedHost) {
        val previous = store.find(host.id)
        store.upsert(host)
        hosts.value = store.list()
        // As the list has it, its secrets sealed: what the dialog opened is the same host again.
        val saved = store.find(host.id) ?: return
        if (previous != saved) {
            if (previous == null || connections.wanted(saved.id)) restartConnection(saved)
            else connections.stop(saved.id)
        }
        updateWatchNotification()
    }

    fun deleteHost(id: String) {
        if (store.lastHost() == id) store.setLastHost(null, terminalOpen = false)
        connections.stop(id)
        store.delete(id)
        connections.forgetBackground(id)
        hosts.value = store.list()
        updateWatchNotification()
        connections.marks.forget(id)
    }

    /**
     * Import hosts and Export hosts. Its changes reach the connections as a saved host's do: a new or
     * changed host connects again (or stays stopped when its monitoring is off).
     */
    val hostImport: HostImporter = HostImporter(
        app = app,
        store = store,
        scope = viewModelScope,
        onChanged = ::hostsImported,
        rexHosts = { id -> connections[id]?.session?.hostList() },
        profiles = { connections.profiles.value },
        toBackupFile = { settingsBackup.readUri(it) },
        toBackupText = { settingsBackup.readText(it) },
    )

    private fun hostsImported() {
        val before = hosts.value.associateBy { it.id }
        val after = store.list()
        hosts.value = after
        after.filter { before[it.id] != it }.forEach {
            if (connections.wanted(it.id)) restartConnection(it) else connections.stop(it.id)
        }
        updateWatchNotification()
    }

    /**
     * Settings › Backup: the settings and hosts to one file, and such a file back. Its hosts reach the
     * connections as Import hosts' do; its settings are written through the setters the settings
     * pages use.
     */
    val settingsBackup: SettingsBackupper = SettingsBackupper(
        app = app,
        store = store,
        scope = viewModelScope,
        read = ::phoneSettings,
        write = ::writeSettings,
        onHostsChanged = ::hostsImported,
        showKeys = hostImport::showKeys,
        hostList = hostImport,
        backgroundMode = { Alerts.enabled.value },
        accounts = { connections.profiles.value },
    )

    private fun phoneSettings() = PhoneSettings(
        appearance = Appearance(designMode.value.toBackup(), terminalColors.value, textSize.value.toBackup()),
        fontScale = fontScale.value,
        alertPrefs = alertPrefs.value,
        backgroundMode = Alerts.enabled.value,
        filter = homeFilter.value,
        activity = activityPrefs.value,
        background = background.value,
        reopenLastTab = reopenLastTab.value,
        quickReplies = quickReplies.value.items,
        templates = launchTemplates.value,
        terminalFont = terminalFont.value.selected,
        keyBarMode = keyBarMode.value,
        keyBarDeskHides = keyBarDeskHides.value,
        ctrlC = keyBarCtrlC.value,
        keyArrangement = keyArrangement.value,
        gestures = gestures.value,
        security = security.value,
    )

    /** Lays an import's settings on the phone, each through the setter its own page uses; false when background alerts could not be turned on. */
    private fun writeSettings(w: SettingsWrite): Boolean {
        w.appearance?.let { a ->
            setDesignMode(a.app.toDesign())
            setTextSize(a.text.toTextSize())
            setTerminalColors(a.terminal)
        }
        w.fontScale?.let(::setFont)
        w.alertPrefs?.let(::setAlertPrefs)
        w.filter?.let(::setHomeFilter)
        w.reopenLastTab?.let(::setReopenLastTab)
        if (w.activityBySession != null || w.activityIncludeIdle != null) {
            val now = activityPrefs.value
            setActivityPrefs(ActivityPrefs(w.activityBySession ?: now.bySession, w.activityIncludeIdle ?: now.includeIdle))
        }
        w.background.forEach { (id, b) -> connections.setBackground(id, b) }
        w.quickReplies?.let { setQuickReplies(QuickReplies(it)) }
        w.templates.forEach { (id, list) -> setLaunchTemplates(id, list) }
        w.keyBarMode?.let(::setKeyBarMode)
        w.keyBarDeskHides?.let(::setKeyBarDeskHides)
        w.ctrlC?.let(::setKeyBarCtrlC)
        w.keyArrangement?.let(::setKeyArrangement)
        w.gestures?.let(::setGestures)
        // Downloaded first when it is not on the phone yet; the font page shows how it goes.
        w.terminalFont?.let { if (it != terminalFont.value.selected) selectTerminalFont(it) }
        w.security?.let { next ->
            // The lock needs the phone's own screen lock to ask for: without one it stays off.
            val lock = next.lock && AppLockGate.deviceSecure(getApplication())
            if (next.lock && !lock) toast(getApplication(), getApplication<Application>().getString(R.string.security_backup_lock_not_on))
            setSecurity(next.copy(lock = lock))
        }
        w.tailnetJoin?.let { j ->
            if (j.join) {
                // Its identity was put back: the node comes up as itself, with no setup key or sign-in.
                joinTailnet(j.backend, j.hostname, managementUrl = j.managementUrl)
            } else {
                // Only the join flow's pre-fill: the person gives the key or signs in.
                store.setTailscale(
                    tailscale.value.copy(hostname = j.hostname.trim(), backend = j.backend, managementUrl = j.managementUrl.trim()),
                )
                tailscale.value = connections.storedTailscale()
            }
        }
        val on = w.backgroundMode ?: return true
        if (on == Alerts.enabled.value) return true
        if (on && !Alerts.allowed(getApplication())) return false
        setAlerts(on)
        return true
    }

    /** Confirm only the key of the host whose dialog was displayed. */
    fun trustSshHostKey(hostId: String, fingerprint: String) {
        val current = store.find(hostId) ?: return
        val pending = connections[hostId] ?: return
        val problem = pending.state.problem ?: return
        if (!current.viaSsh || pending.target != current || fingerprint.isBlank() ||
            problem.detail != fingerprint ||
            problem.trouble !in setOf(Trouble.SshHostKeyUnknown, Trouble.SshHostKeyChanged)) return
        saveHost(current.copy(sshHostKey = fingerprint))
        connect(store.find(hostId) ?: return)
    }

    /** A manual connect is remembered, so the host connects again when the app starts; it does not select a terminal. */
    fun connect(target: SavedHost) {
        // A menu callback may hold an old host object after an edit or deletion.
        val saved = store.find(target.id) ?: return
        connections.ensureConnected(saved)
        updateWatchNotification()
    }

    /** Set once a notification opened the app, so Help does not start its tour over what the person came for. */
    private var openedFromAlert = false

    /** Opens the pane an alert names; a host removed since says so, and its notifications go. */
    fun openAlert(target: AlertTarget) {
        openedFromAlert = true
        val saved = store.find(target.hostId) ?: return hostGone(target.hostId)
        if (!connections.wanted(saved.id)) return
        enterSession(saved, Opening.Existing(saved.id, target.sessionId, blockId = target.blockId)) {
            openSession(target.sessionId, target.blockId)
            if (shownPane(state.value) != (target.sessionId to target.blockId)) {
                throw me.leaver.rexpocket.core.NotReadyException("The alert's pane no longer exists")
            }
        }
    }

    private val _hostLink = MutableStateFlow<HostLink.Read.Ok?>(null)

    /** A `rexpocket://add` link waiting for Add host to open filled in; [hostLinkShown] clears it. */
    val hostLink: StateFlow<HostLink.Read.Ok?> = _hostLink

    /** Set once a host link opened the app, so the start-up resume does not bring a tab over its dialog. */
    private var openedFromLink = false

    /**
     * A `rexpocket://add` link, tapped or read from a QR code: Add host opens filled in, for the
     * person to check and save. Nothing is saved from the link alone; a bad link says so.
     */
    fun openHostLink(uri: String) {
        openedFromLink = true
        when (val link = HostLink.parse(uri)) {
            is HostLink.Read.Ok -> {
                Diagnostics.event(CONN_TAG, "host link opened")
                _hostLink.value = link
            }
            is HostLink.Read.Refused -> {
                Diagnostics.event(CONN_TAG, "host link refused: ${link.why}")
                toast(getApplication(), getApplication<Application>().getString(R.string.host_link_refused))
            }
        }
    }

    fun hostLinkShown() {
        _hostLink.value = null
    }
    /** A host's group summary was tapped: the app at that host's home. A host no longer saved says so instead. */
    fun openHostAlerts(hostId: String) {
        openedFromAlert = true
        if (store.find(hostId) == null) return hostGone(hostId)
        showHome()
    }

    /** The home widget's tap: the home, on Activity, where the widget's counts come from. */
    fun openActivity() {
        setHomeFilter(HomeFilter.Activity)
        showHome()
    }

    /** True from a Quick Settings tile's ask for Settings › Background and notifications until the sheet shows it. */
    val notificationsRequest = MutableStateFlow(false)

    /** A tile's long press, or its way to allow notifications: the home, with that settings page on it. */
    fun openNotifications() {
        showHome()
        notificationsRequest.value = true
    }

    fun notificationsShown() {
        notificationsRequest.value = false
    }

    /** An alert of a host that was removed since: it says so and its notifications go. */
    private fun hostGone(hostId: String) {
        val app = getApplication<Application>()
        Alerts.clearHost(app, hostId)
        showHome()
        toast(app, app.getString(R.string.alerts_host_gone))
    }

    /** An alert link this install cannot check: the home, which the activity's toast explains. */
    fun alertExpired() {
        openedFromAlert = true
        showHome()
    }

    private val _share = MutableStateFlow<ShareOffer?>(null)

    /** What another app shared, waiting for the person to send it to a pane or cancel. */
    val share: StateFlow<ShareOffer?> = _share

    /** Set once something shared came in, so the start-up resume does not jump past its sheet. */
    private var openedFromShare = false

    /** True when a link, a notification or something shared started the app: not a start for Help's tour to begin on. */
    internal val openedForSomething: Boolean get() = openedFromAlert || openedFromLink || openedFromShare

    /**
     * Holds what another app shared until it is sent with a tap: nothing goes to a pane on its own.
     * It is offered for the pane the phone showed last, on the host it showed it on, which is
     * connected now if it is not already; without one, the picker is open from the start.
     */
    fun offerShare(request: ShareRequest) {
        openedFromShare = true
        val saved = store.lastHost()?.let(store::find) ?: hosts.value.singleOrNull()
        val sessionId = saved?.let { store.lastSession(it.id) }
        val blockId = if (saved != null && sessionId != null) store.lastPane(saved.id, sessionId) else null
        val target = if (saved != null && sessionId != null && blockId != null) ShareTarget(saved.id, sessionId, blockId) else null
        _share.value = ShareOffer(request, target, choosing = target == null)
        if (saved != null) connect(saved)
    }

    /** Opens or closes the pane picker of the shared item's sheet. */
    fun chooseShareTarget(choosing: Boolean) {
        _share.value = _share.value?.copy(choosing = choosing)
    }

    /** The picker's choice; a pane of another host connects to that host first. */
    fun shareTo(target: ShareTarget) {
        val offer = _share.value ?: return
        _share.value = offer.copy(target = target, choosing = false)
        store.find(target.hostId)?.let { connect(it) }
    }

    /** The picker's host row: connects to it, so its sessions can be listed. */
    fun shareConnect(target: SavedHost) {
        if (connections[target.id]?.state?.phase == Phase.Failed) retryNow(target.id) else connect(target)
    }

    fun cancelShare() {
        _share.value = null
    }

    /**
     * Sends what was shared to its pane, on the person's tap: text as a paste (never followed by
     * Enter) and files through the upload pill, then shows the pane.
     */
    fun sendShare() {
        val offer = _share.value ?: return
        val target = offer.target ?: return
        val saved = store.find(target.hostId) ?: return
        if (!offer.canSend(connections[target.hostId]?.state)) return
        _share.value = null
        val text = offer.request.text
        enterSession(saved, Opening.Existing(saved.id, target.sessionId, blockId = target.blockId)) {
            openSession(target.sessionId, target.blockId)
            if (shownPane(state.value) != (target.sessionId to target.blockId)) {
                throw NotReadyException("The shared pane no longer exists")
            }
            if (!text.isNullOrEmpty()) paste(text)
        }
        if (offer.request.files.isNotEmpty()) uploadShared(target, offer.request.files)
    }

    /**
     * Uploads shared files to [target] one after another once its terminal is on screen, as the
     * pill does for a picked file. The first that fails stays on the pill, and the ones after it
     * are not sent.
     */
    private fun uploadShared(target: ShareTarget, files: List<SharedFile>) {
        viewModelScope.launch {
            val pane = target.sessionId to target.blockId
            val shown = withTimeoutOrNull(SHARE_OPEN_MS) {
                terminalUi.first { it.route == Route.Term && it.hostId == target.hostId && it.pane == pane }
            } ?: return@launch
            val at = TerminalTarget(target.hostId, target.sessionId, target.blockId)
            for (file in files) {
                if (!isCurrentTarget(shown.epoch, at)) return@launch
                uploadController.attach(shown.epoch, at, file.uri)
                // The pill clears itself once a file is sent; a failure stays on it and ends the run.
                val ended = upload.first { it == null || (!it.running && it.phase != UploadPhase.Done) }
                if (ended != null) return@launch
            }
        }
    }
    /** Cancel actions before releasing a pane; a late Take over must not reclaim it. */
    private fun queueTerminalCleanup(opening: Job? = null): Deferred<Unit> {
        val old = session
        return terminalCoordinator.retire(opening) {
            if (old != null) withContext(NonCancellable) { old.deactivateTerminal() }
        }
    }

    private fun invalidateTerminal(): Deferred<Unit> {
        backgroundReleaseJob?.cancel()
        backgroundReleaseJob = null
        val opening = openingJob
        openingJob = null
        _opening.value = null
        _terminalEpoch.value += 1
        displayedPane = null
        route.value = Route.Home
        val cleanup = queueTerminalCleanup(opening)
        clearUpload()
        syncTerminalUi()
        return cleanup
    }

    private fun isCurrentTerminal(epoch: Long): Boolean =
        epoch == _terminalEpoch.value && route.value == Route.Term

    private fun isCurrentTarget(epoch: Long, target: TerminalTarget?): Boolean {
        if (!isCurrentTerminal(epoch) || target == null || _selectedHostId.value != target.hostId) return false
        val pane = session?.state?.value?.let(::shownPane) ?: return false
        return pane.first == target.sessionId && pane.second == target.blockId
    }

    fun openSession(epoch: Long, id: String) {
        if (isCurrentTerminal(epoch)) host?.let { openSessionOn(it, id) }
    }

    fun openTab(epoch: Long, sessionId: String, windowId: String) {
        if (isCurrentTerminal(epoch)) host?.let { openTabOn(it, sessionId, windowId) }
    }

    fun newTab(epoch: Long, sessionId: String) {
        if (isCurrentTerminal(epoch)) host?.let { newTabOn(it, sessionId) }
    }

    fun openSessionOn(target: SavedHost, id: String) =
        enterSession(target, Opening.Existing(target.id, id)) { openSession(id, store.lastPane(target.id, id)) }

    fun createSessionOn(target: SavedHost) =
        enterSession(target, Opening.New(target.id)) { createShell(null) }

    fun openTabOn(target: SavedHost, sessionId: String, windowId: String) =
        enterSession(target, Opening.Existing(target.id, sessionId, windowId)) {
            openSession(sessionId, store.lastPane(target.id, sessionId), windowId)
        }

    /** Opens one pane of a tab: an activity row opens the pane whose program reported, not the tab's other pane. */
    fun openPaneOn(target: SavedHost, sessionId: String, windowId: String, blockId: String) =
        enterSession(target, Opening.Existing(target.id, sessionId, windowId)) {
            openSession(sessionId, blockId, windowId)
        }

    fun newTabOn(target: SavedHost, sessionId: String) =
        enterSession(target, Opening.NewTab(target.id, sessionId)) {
            openSession(sessionId, store.lastPane(target.id, sessionId))
            newWindow()
        }

    /**
     * Runs [template] on [target]: a new tab in [sessionId] that starts in its directory with its
     * command, shown on the phone; a new session with that tab when no session is given.
     */
    fun runTemplate(target: SavedHost, sessionId: String?, template: LaunchTemplate) {
        if (sessionId == null) {
            enterSession(target, Opening.New(target.id)) { createShell(null, template) }
        } else {
            enterSession(target, Opening.NewTab(target.id, sessionId)) {
                openSession(sessionId, store.lastPane(target.id, sessionId))
                newWindow(template)
            }
        }
    }

    /**
     * The home's session and tab sheets, on [hostId]: rename, move, close and end by id, without
     * attaching the session. A failure is said on the home, with a Retry that sends it again.
     */
    fun manage(hostId: String, action: HomeAction) {
        val s = connections[hostId]?.session
        if (s == null) {
            _homeNotices.tryEmit(HomeNotice.Failed(hostId, action, getApplication<Application>().getString(R.string.home_needs_connect)))
            return
        }
        viewModelScope.launch {
            try {
                when (action) {
                    is HomeAction.RenameSession -> s.renameSession(action.label, action.sessionId)
                    is HomeAction.EndSession -> s.destroySession(action.sessionId)
                    is HomeAction.RenameTab -> s.renameWindow(action.label, action.windowId, action.sessionId)
                    is HomeAction.CloseTab -> s.closeWindow(action.windowId, action.sessionId)
                    is HomeAction.MoveSession -> s.moveSession(action.sessionId, action.to)
                    is HomeAction.MoveTab -> s.moveWindow(action.sessionId, action.windowId, action.to)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val detail = e.toProblem().detail ?: e.message ?: e.javaClass.simpleName
                _homeNotices.tryEmit(HomeNotice.Failed(hostId, action, detail))
            }
        }
    }

    internal fun cachedHome(hostId: String): CachedHome = store.cachedHome(hostId)

    private fun enterSession(
        target: SavedHost,
        what: Opening,
        resume: Boolean = false,
        open: suspend PocketSession.() -> Unit,
    ) {
        if (_opening.value?.blocks(what) == true) return
        connect(target)
        val c = connections[target.id] ?: return
        if (c.state.phase == Phase.Failed) {
            // A tap on an unreachable host still supersedes a pending restore or open.
            // Browsing keeps an already-visible wide-screen terminal intact.
            if (!resume) browseHome()
            return
        }
        val cleanup = invalidateTerminal()
        _selectedHostId.value = target.id
        _pocket.value = c.state
        syncTerminalUi()
        // A new tap is remembered only after it opens. An automatic restore keeps the prior
        // intent if the process dies while connecting; browsing or a failed open clears it.
        store.setLastHost(target.id, terminalOpen = resume)
        val epoch = _terminalEpoch.value
        // Restore is tracked by openingJob, while Home remains browsable. Keeping its row
        // marker empty lets a user's drag cancel restore, as it does in the single-host UI.
        _opening.value = if (resume) null else what
        openingJob = viewModelScope.launch {
            try {
                val s = withTimeout(30_000) {
                    val ready = c.ready.await()
                    val state = ready.state.first { it.phase == Phase.Live || it.phase == Phase.Failed }
                    if (state.phase != Phase.Live) return@withTimeout null
                    ready
                } ?: return@launch
                // The preceding terminal collector and actions have to finish before another can take a pane,
                // those of a screen that has gone as well.
                connections.retirements[target.id]?.join()
                cleanup.await()
                if (selectedConnection !== c || epoch != _terminalEpoch.value) return@launch
                // A cleanup may have had to reconnect this same host to abandon an uncertain claim.
                withTimeout(30_000) { s.state.first { it.phase == Phase.Live } }
                if (selectedConnection !== c || epoch != _terminalEpoch.value) return@launch
                s.open()
                if (selectedConnection === c && epoch == _terminalEpoch.value) {
                    publish(c, s.state.value)
                    displayedPane = shownPane(s.state.value)
                    if (shouldLeaveTerminal(s.state.value)) showHome() else showTerminal()
                }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                c.session?.note(Problem(Trouble.TimedOut, null))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                c.session?.note(e.toProblem())
            } finally {
                if (epoch == _terminalEpoch.value) {
                    // A failed restore must not retry an unattainable session next launch. An
                    // Activity teardown cancels this job and preserves the prior intent instead.
                    if (isActive && route.value == Route.Home) store.setLastHost(target.id, terminalOpen = false)
                    _opening.value = null
                    openingJob = null
                }
            }
        }
    }

    /**
     * Connects the hosts that were connected, the one open last first, and reopens the terminal that
     * was open: on every launch with [reopenLastTab], else only when [recreated] (Android closed the
     * app, not the person).
     */
    fun restore(recreated: Boolean = false) {
        if (restored) return
        restored = true
        connections.control.begin()
        // The list read when this view model was made: the hosts' JSON is not parsed again here.
        val saved = hosts.value
        val last = store.lastHost()?.let { id -> saved.firstOrNull { it.id == id } }
        val wanted = connections.launchHosts(last?.id, saved)
        wanted.forEach { connections.ensureConnected(it) }
        updateWatchNotification()
        // An alert, a host link, a share or a user tap may already have selected a terminal, asked
        // for a dialog, or be waiting on its sheet, before this startup effect.
        if (_selectedHostId.value != null || openedFromLink || openedFromShare || !store.terminalWasOpen() ||
            !(reopenLastTab.value || recreated) || last == null || wanted.none { it.id == last.id }) return
        resumeTerminal(last)
    }

    /** The restore is an ordinary cancellable open, registered before its host is ready. */
    private fun resumeTerminal(target: SavedHost) {
        val sid = store.lastSession(target.id) ?: return
        enterSession(target, Opening.Existing(target.id, sid), resume = true) {
            if (state.value.sessions.none { it.id == sid }) throw CancellationException("Remembered session is gone")
            // The bootstrap usually chose this session already (it asked for it): no second attach.
            openSession(sid, store.lastPane(target.id, sid), trustBootstrap = true)
            // The pane is laid out once, in the chosen font: its face is nearly always known by now.
            withTimeoutOrNull(FONT_WAIT_MS) { fontController.checked.await() }
        }
    }

    /** A transport replacement keeps the user's navigation intent, without replaying creates. */
    private fun restartConnection(target: SavedHost) {
        val resume = _selectedHostId.value == target.id && route.value == Route.Term && store.terminalWasOpen()
        connections.stop(target.id)
        connections.ensureConnected(target)
        if (resume) resumeTerminal(target)
    }

    /**
     * Looks for a newer build and downloads it. Starting the app only asks when the last check is
     * old; the settings row asks every time it is tapped.
     */
    fun checkForUpdates(force: Boolean = false) {
        viewModelScope.launch { updater.check(force) }
    }

    /** Downloads the release the check offered; nothing is fetched before this is called. */
    fun downloadUpdate() {
        updateJob = viewModelScope.launch { updater.download() }
    }

    /**
     * Takes the other update channel from now on. Whatever the last check offered belongs to the
     * channel being left, so a download of it is stopped and the next check runs at once.
     */
    fun setUpdateChannel(channel: UpdateChannel) {
        updateJob?.cancel()
        updater.setChannel(channel)
        viewModelScope.launch { updater.check(force = true) }
    }

    /** Opens the system installer on the downloaded APK; see [Updater.install]. */
    fun installUpdate(): InstallResult = updater.install()

    /** The shown pane's bytes for as long as the screen collects them; see [PocketSession.watchPane]. */
    /** Only the visible terminal collects a data stream; all other hosts keep their control links. */
    fun watchPane(epoch: Long, target: TerminalTarget?, blockId: String): Flow<TerminalFeed> {
        val c = selectedConnection ?: return emptyFlow()
        val s = c.session ?: return emptyFlow()
        if (!isCurrentTerminal(epoch) || target == null || target.hostId != c.target.id ||
            target.blockId != blockId) return emptyFlow()
        val pane = target.sessionId to target.blockId
        return channelFlow {
            combine(terminalStreamActive, s.state) { keepStream, st ->
                keepStream && st.phase == Phase.Live && shownPane(st) == pane
            }.distinctUntilChanged().collectLatest { ready ->
                if (!ready || !isCurrentTarget(epoch, target) || selectedConnection !== c) return@collectLatest
                val job = terminalCoordinator.startStream(release = { s.deactivateTerminal() }) stream@{
                    if (!isCurrentTarget(epoch, target) || selectedConnection !== c || !terminalStreamActive.value ||
                        s.state.value.phase != Phase.Live) return@stream
                    s.watchPane(blockId).collect { send(it) }
                }
                try {
                    job.await()
                } catch (e: CancellationException) {
                    // A navigation retirement can cancel the producer without cancelling this
                    // collector. A real collector cancellation must still propagate.
                    currentCoroutineContext().ensureActive()
                } catch (e: Exception) {
                    channel.close(e)
                } finally {
                    val cleanup = terminalCoordinator.finishStream(job)
                    withContext(NonCancellable) {
                        job.cancelAndJoin()
                        cleanup?.await()
                    }
                }
            }
        }.flowOn(Dispatchers.Main.immediate)
    }

    fun retryNow(hostId: String) {
        val c = connections[hostId] ?: return
        if (c.sessionJob?.isActive == true) c.session?.retryNow()
        else {
            val target = store.find(hostId) ?: return
            restartConnection(target)
        }
    }

    fun dismissNotice(epoch: Long, id: Long) {
        if (isCurrentTerminal(epoch)) session?.dismissNotice(id)
    }

    fun dismissHostNotice(hostId: String, id: Long) {
        connections[hostId]?.session?.dismissNotice(id)
    }

    /**
     * Polling a screen nobody sees only drains the battery. Coming back, the session checks its
     * connection, because Android may have cut it while the app was away. The node's own paths are
     * redone only if the network changed in the meantime: they are not what Android cuts, and
     * redoing them on every return made each app switch wait for them to be found again.
     */
    fun setForeground(visible: Boolean) {
        val returning = visible && !foreground
        val leaving = !visible && foreground
        foreground = visible
        val builtInTailnet = connections.values.any { connections.usesBuiltInTailscale(it) }
        if (returning) {
            backgroundReleaseJob?.cancel()
            backgroundReleaseJob = null
            terminalStreamActive.value = true
            if (pocket.value.phase == Phase.Live) {
                returnedAt = 0L
                lastReturn = "already live on return"
            } else {
                returnedAt = SystemClock.elapsedRealtime()
            }
            val pathKind = when {
                builtInTailnet -> "tailnet"
                host?.viaTailscale == true -> "tailnet(external)"
                else -> "direct"
            }
            Diagnostics.event(CONN_TAG, "returned: phase ${pocket.value.phase}, $pathKind")
        }
        if (leaving) {
            val opening = openingJob
            openingJob = null
            _opening.value = null
            if (route.value == Route.Term) {
                opening?.cancel()
                // Keep the terminal stream and pane ownership warm across brief app switches so
                // returning within the grace window needs no full snapshot reload or PTY resize.
                backgroundReleaseJob?.cancel()
                backgroundReleaseJob = viewModelScope.launch {
                    delay(BACKGROUND_TERMINAL_GRACE_MS)
                    if (!foreground) {
                        terminalStreamActive.value = false
                        queueTerminalCleanup()
                    }
                }
            } else {
                queueTerminalCleanup(opening)
            }
        }
        connections.setForeground(visible)
    }

    /** When the app last came back to the screen, until the connection is live again. */
    private var returnedAt = 0L

    /** How the last return to the screen went, for the report's header. */
    private var lastReturn = ""

    /**
     * Builds the report the diagnostics sheet hands out and passes it to [use] on the main thread,
     * or null when it could not be made. What the app knows now is read here, on the caller's
     * thread; the log file and the masking, which can be megabytes, are not.
     */
    fun buildDiagnosticReport(limit: Int, use: (String?) -> Unit) {
        val inputs = diagnosticInputs()
        viewModelScope.launch {
            val text = withContext(Dispatchers.Default) {
                try {
                    Diagnostics.report(getApplication(), inputs.facts, inputs.secrets, limit)
                } catch (e: Exception) {
                    Diagnostics.event(CONN_TAG, "report failed: ${e.message}")
                    null
                }
            }
            use(text)
        }
    }

    private fun diagnosticInputs(): DiagnosticInputs = buildDiagnosticInputs(
        state = pocket.value,
        open = host,
        route = route.value,
        hosts = hosts.value,
        hostStates = hostStates.value,
        seenMarks = seenMarks.value,
        now = System.currentTimeMillis(),
        tailscale = tailscale.value,
        tailnetError = tailnetError.value,
        tailscaleStatus = tailscaleStatus.value,
        tailnetStage = tailnetStage.value,
        connectProgress = connectProgress.value,
        tailnetPaths = tailnetPaths.value,
        alerts = alerts.value,
        foreground = foreground,
        lastReturn = lastReturn,
        fontScale = fontScale.value,
        upload = upload.value,
    )

    fun disconnect(hostId: String) {
        Diagnostics.event(CONN_TAG, "disconnect $hostId")
        if (store.lastHost() == hostId) store.setLastHost(null, terminalOpen = false)
        connections.disconnect(hostId)
        updateWatchNotification()
    }

    /** Back to the list keeps every control connection, not the terminal stream or ownership. */
    fun showHome() {
        store.setLastHost(_selectedHostId.value, terminalOpen = false)
        invalidateTerminal()
    }

    fun showHome(epoch: Long) {
        if (isCurrentTerminal(epoch)) showHome()
    }

    /** Browsing the home pane on a wide screen leaves the adjacent terminal open. */
    fun browseHome() {
        if (shouldCancelOnBrowse(route.value, _opening.value, openingJob?.isActive == true, store.terminalWasOpen())) {
            showHome()
        }
    }

    private fun showTerminal() {
        store.setLastHost(_selectedHostId.value, terminalOpen = true)
        route.value = Route.Term
        syncTerminalUi()
    }

    /** The terminal's default text size, for new tabs and every tab that has not set its own. */
    fun setFont(scale: Float) {
        val next = TextScale.clamp(scale)
        fontScale.value = next
        store.setFontScale(next)
    }

    /**
     * Sends a file or image the picker returned to the pane shown when it was picked. The copy in
     * the cache is what is sent, so the picker's stream closing later cannot shorten the upload;
     * it is deleted once the pill is dismissed.
     */
    fun attachUpload(epoch: Long, target: TerminalTarget?, uri: Uri) = uploadController.attach(epoch, target, uri)

    /** Sends again only to the original pane, and never after an uncertain half-close. */
    fun retryUpload(epoch: Long, target: TerminalTarget?) = uploadController.retry(epoch, target)

    /** Cancel the captured attempt; late progress or failure must not write into a replacement. */
    fun cancelUpload(epoch: Long, target: TerminalTarget?) = uploadController.cancel(epoch, target)

    fun dismissUpload(epoch: Long, target: TerminalTarget?) = uploadController.dismiss(epoch, target)

    private fun clearUpload() = uploadController.clear()

    fun act(epoch: Long, target: TerminalTarget?, block: suspend PocketSession.() -> Unit) {
        if (!isCurrentTarget(epoch, target) || !foreground) return
        val s = session ?: return
        if (s.state.value.phase != Phase.Live) return
        terminalCoordinator.launchAction action@{
            if (!isCurrentTarget(epoch, target) || session !== s || !foreground ||
                s.state.value.phase != Phase.Live) return@action
            try {
                s.block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isCurrentTarget(epoch, target)) s.note(e.toProblem())
            }
        }
    }

    /** Answers an open `rex.ui` prompt on [hostId] without being tied to a single terminal pane. */
    fun replyPrompt(hostId: String, callId: String, reply: PromptReply) {
        val s = connections[hostId]?.session ?: return
        viewModelScope.launch {
            try {
                s.replyPrompt(callId, reply)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                s.note(e.toProblem())
            }
        }
    }

    /** The connection of [hostId] is going: the terminal it shows is retired first. */
    private fun release(hostId: String) {
        clipboardReadGate.clearHost(hostId)
        if (_clipboardReadPrompt.value?.scope?.hostId == hostId) _clipboardReadPrompt.value = null
        if (_selectedHostId.value != hostId) return
        invalidateTerminal()
        _selectedHostId.value = null
        _pocket.value = PocketState()
        syncTerminalUi()
    }
}

/** How long an open terminal stream and pane claim stay warm after switching away from the app. */
private const val BACKGROUND_TERMINAL_GRACE_MS = 60_000L

/** How long a share waits for its pane to come on screen before its files are given up on. */
private const val SHARE_OPEN_MS = 60_000L

/** How long going back to the last tab at launch waits for the chosen font's face. */
private const val FONT_WAIT_MS = 1_000L

/** How long a sent file stays on screen as green before the pill clears itself. */

/** What a failure says in the report: its kind, then whatever the exception carried. */
internal fun Problem.describe(): String = trouble.toString() + (detail?.let { ": $it" } ?: "")

/**
 * Browsing may cancel a restore or an existing-session open. A pending create cannot be undone
 * at Rex, so cancelling it would let a repeated tap create a duplicate session or tab.
 */
internal fun shouldCancelOnBrowse(
    route: Route,
    opening: Opening?,
    navigationActive: Boolean,
    terminalWasOpen: Boolean,
): Boolean = route == Route.Home && opening?.isCreate != true && (navigationActive || terminalWasOpen)

/**
 * True when the terminal screen has nothing left to show and should return to the session list.
 * A live session whose view is momentarily null (such as while switching to the next session after
 * destroying one) keeps the terminal open until that session's view arrives. A pane that closed
 * under the screen is a note, which stays until the person leaves it, even when no pane is left.
 */
internal fun shouldLeaveTerminal(state: PocketState): Boolean {
    if (state.phase != Phase.Live) return false
    val active = state.activeSessionId ?: return true
    val view = state.view ?: return false
    if (state.closed?.sessionId == view.sessionId) return false
    return view.sessionId == active && view.focusedBlock() == null
}

/** What the home tells in a snackbar of its own accord. */
sealed interface HomeNotice {
    /** Approve or Deny found the pane asking something else: nothing was sent, and the pane opens. */
    data class PromptChanged(val hostId: String, val sessionId: String, val windowId: String, val blockId: String) : HomeNotice

    /** Approve or Deny could not reach the pane. */
    data object NotAnswered : HomeNotice

    /** A sheet's action that Rex refused or that did not get through; Retry sends it again. */
    data class Failed(val hostId: String, val action: HomeAction, val detail: String) : HomeNotice
}

internal fun shownPane(st: PocketState): Pair<String, String>? {
    val sid = st.activeSessionId ?: return null
    val block = st.view?.takeIf { it.sessionId == sid }?.focusedBlock()?.id ?: return null
    return sid to block
}

/** Connection diagnostics: `adb logcat -s RexPocketConn`. */
internal const val CONN_TAG = "RexPocketConn"

private const val TERMINAL_PREFS = "terminal"
private const val KEY_PINCH_HINT_SEEN = "pinch_hint_seen"
