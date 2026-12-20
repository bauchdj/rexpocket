package me.leaver.rexpocket.ui

import android.app.Application
import android.util.Log
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.leaver.rexpocket.BuildConfig
import me.leaver.rexpocket.R
import me.leaver.rexpocket.alerts.Alert
import me.leaver.rexpocket.alerts.AlertAction
import me.leaver.rexpocket.alerts.AlertOutcome
import me.leaver.rexpocket.alerts.AlertTarget
import me.leaver.rexpocket.alerts.Alerts
import me.leaver.rexpocket.alerts.ProgressNote
import me.leaver.rexpocket.alerts.BackgroundTile
import me.leaver.rexpocket.alerts.alertText
import me.leaver.rexpocket.alerts.noteText
import me.leaver.rexpocket.alerts.replyOffered
import me.leaver.rexpocket.alerts.answerStamp
import me.leaver.rexpocket.core.AlertKind
import me.leaver.rexpocket.core.AlertMove
import me.leaver.rexpocket.core.AlertPrefs
import me.leaver.rexpocket.core.BackgroundKeep
import me.leaver.rexpocket.core.CheckFailure
import me.leaver.rexpocket.core.CheckRoute
import me.leaver.rexpocket.core.CheckRouteException
import me.leaver.rexpocket.core.ClientInfo
import me.leaver.rexpocket.core.ClientOpen
import me.leaver.rexpocket.core.ConnectProgress
import me.leaver.rexpocket.core.ConnectStep
import me.leaver.rexpocket.core.Endpoint
import me.leaver.rexpocket.core.Connectable
import me.leaver.rexpocket.core.ConnectableKind
import me.leaver.rexpocket.core.FileUpload
import me.leaver.rexpocket.core.NotReadyException
import me.leaver.rexpocket.core.BellMove
import me.leaver.rexpocket.core.HostBackground
import me.leaver.rexpocket.core.HostDialer
import me.leaver.rexpocket.core.HostRoute
import me.leaver.rexpocket.core.ListedSession
import me.leaver.rexpocket.core.PaneSignal
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.PocketSession
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.Problem
import me.leaver.rexpocket.core.ProblemException
import me.leaver.rexpocket.core.RexClient
import me.leaver.rexpocket.core.RouteCursor
import me.leaver.rexpocket.core.RouteVia
import me.leaver.rexpocket.core.SshCredentials
import me.leaver.rexpocket.core.SshSettings
import me.leaver.rexpocket.core.SshTunnel
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.TailnetPath
import me.leaver.rexpocket.core.TailnetProfile
import me.leaver.rexpocket.core.TailnetProfiles
import me.leaver.rexpocket.core.TailnetRoute
import me.leaver.rexpocket.core.LinkState
import me.leaver.rexpocket.core.TailnetStage
import me.leaver.rexpocket.core.TailscaleMode
import me.leaver.rexpocket.core.Trouble
import me.leaver.rexpocket.core.explainTailnetProblem
import me.leaver.rexpocket.core.hostLinkState
import me.leaver.rexpocket.core.linkState
import me.leaver.rexpocket.core.markCovers
import me.leaver.rexpocket.core.PromptAnswer
import me.leaver.rexpocket.core.mergeMarks
import me.leaver.rexpocket.core.seenMark
import me.leaver.rexpocket.core.tabsWithProgress
import me.leaver.rexpocket.core.tailnetRoute
import me.leaver.rexpocket.core.tailnetStage
import me.leaver.rexpocket.data.BackgroundStore
import me.leaver.rexpocket.data.QuickReplyStore
import me.leaver.rexpocket.data.HomeMarks
import me.leaver.rexpocket.data.HostStore
import me.leaver.rexpocket.data.SavedHost
import me.leaver.rexpocket.data.TailscaleSettings
import me.leaver.rexpocket.data.TailnetPolicyStore
import me.leaver.rexpocket.data.TailnetProfileStore
import me.leaver.rexpocket.diagnostics.Diagnostics
import me.leaver.rexpocket.net.NetbirdConfig
import me.leaver.rexpocket.net.NetworkWatcher
import me.leaver.rexpocket.net.TailnetConfig
import me.leaver.rexpocket.net.TailnetNode
import me.leaver.rexpocket.net.TailnetNodes
import me.leaver.rexpocket.net.TailscaleConfig
import me.leaver.rexpocket.net.TailscaleStatus
import okhttp3.OkHttpClient
import java.util.UUID

/** What the screen gives up when a connection goes. */
internal interface ConnectionScreen {
    /**
     * The terminal of [hostId] is about to lose its connection: ends the screen's use of it. The
     * retirement of its pane is registered in [Connections.retirements] as it is queued.
     */
    fun release(hostId: String)
}

/**
 * The connections of the process: one control connection per connected host, kept for as long as
 * the process wants them, not as long as a screen is showing. The view model is only the screen's
 * watcher of them, so recreating the activity does not redial anything; with background alerts on,
 * leaving the app does not drop them either.
 *
 * The one instance lives in the application and runs on the main thread, like the view model did.
 */
internal class Connections private constructor(private val app: Application) {
    /** The one store: it caches the sessions each host last showed, so a second one would not see them. */
    val store = HostStore(app)

    /** Which done and failed panes were seen, by host and pane; the home and the alerts read it. */
    val marks = HomeMarks(app)
    /** Opens what `rex open` on the desk sends, from the screen that is in front. */
    internal val clientOpener = AndroidClientOpen(app)
    private val nodes = TailnetNodes.of(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val registry = HostConnectionManager(scope, teardown)

    val states: StateFlow<Map<String, PocketState>> = registry.states
    val paths: StateFlow<Map<String, TailnetPath>> = registry.paths

    /** How far each host still on its way to a live connection has come: see [ConnectProgress]. */
    val progress: StateFlow<Map<String, ConnectProgress>> = registry.progress
    val values: List<HostConnection> get() = registry.values
    val keys: List<String> get() = registry.keys
    operator fun get(id: String?): HostConnection? = registry[id]
    fun isCurrent(c: HostConnection): Boolean = registry.isCurrent(c)
    fun publish(c: HostConnection, state: PocketState): Boolean = registry.publish(c, state)

    /** The screen watching the connections, if one is up. */
    private var screen: ConnectionScreen? = null

    /** Whether the screen is showing. The process starts as if it were: the first screen says otherwise. */
    val foreground = MutableStateFlow(true)

    /** The host whose terminal is on screen; its alerts are settled by being looked at. */
    val shownHost = MutableStateFlow<String?>(null)

    /** Opt-in: also raise a background alert when an actively working pane enters done or idle. */
    val alertOnFinished = MutableStateFlow(store.alertOnFinished())

    /** Which kinds of alert are on. */
    val alertPrefs = MutableStateFlow(store.alertPrefs())

    /** The person's quick replies; a notification's Reply offers the first few as choices. */
    val quickReplyStore = QuickReplyStore(app)
    val quickReplies = MutableStateFlow(quickReplyStore.get())

    /** The networks this build can join, for the dialog to offer; one means there is nothing to choose. */
    val tailnetBackends: List<TailnetBackend> by lazy { nodes.available }

    /**
     * The settings as stored. A backend this build lacks - the choice of another build, such as one
     * with Netbird, which this one was installed over - reads as Tailscale, which is what runs.
     */
    fun storedTailscale(): TailscaleSettings = store.tailscale().let {
        if (it.backend == TailnetBackend.Tailscale || it.backend in tailnetBackends) it else it.copy(backend = TailnetBackend.Tailscale)
    }

    val tailscale = MutableStateFlow(storedTailscale())

    private val profileStore = TailnetProfileStore(app)

    /** The tailnet accounts, and which one each backend runs. */
    val profiles = MutableStateFlow(profileStore.read())

    /** The account [backend]'s node runs. */
    fun accountOf(backend: TailnetBackend): String = profiles.value.activeOf(backend).id

    /** Whether [backend]'s node can keep several accounts now: one run by another app, once that app can. */
    fun keepsAccounts(backend: TailnetBackend): StateFlow<Boolean> = nodes[backend].keepsAccounts

    private fun nodeFor(settings: TailscaleSettings): TailnetNode = nodes[settings.backend]

    private fun configFor(settings: TailscaleSettings, setupKey: String): TailnetConfig = when (settings.backend) {
        TailnetBackend.Tailscale ->
            TailscaleConfig(authKey = "", hostname = settings.hostname, controlUrl = settings.controlUrl, profile = accountOf(settings.backend))
        TailnetBackend.Netbird, TailnetBackend.NetbirdAddon ->
            NetbirdConfig(
                setupKey = setupKey,
                hostname = settings.hostname,
                managementUrl = settings.managementUrl,
                profile = accountOf(settings.backend),
            )
    }

    /**
     * Away long enough to let things go: the park moment a while after the screen went, or a start
     * without a screen. With background mode on, that is when the background choices apply.
     */
    private val settledAway = MutableStateFlow(false)

    /** The id of the tailnet the hosts on the built-in tailnet go through: the one joined. */
    val currentTailnet: String get() = tailscale.value.backend.storageKey

    /** The tailnet [host] goes through, or null for a host that does not use the built-in node. */
    fun tailnetOf(host: SavedHost): String? = currentTailnet.takeIf { usesBuiltInTailscale(host) }

    /** Every tailnet the app can run, each joined or not, from the settings as they are now. */
    private fun specs(): List<TailnetSpec> = tailscale.value.let { settings ->
        nodes.registered.map { backend ->
            TailnetSpec(
                id = backend.storageKey,
                name = backend.displayName,
                node = nodes[backend],
                joined = settings.mode == TailscaleMode.BuiltIn && settings.enabled && settings.backend == backend,
                // The settings as they are at the start, which a join has just written.
                config = { key -> configFor(tailscale.value.copy(backend = backend), key) },
                policyId = accountOf(backend),
            )
        }
    }

    private val policyStore = TailnetPolicyStore(app)

    /** When the node runs: by hand, while the app is open or when a host needs it, in the background. */
    val control: TailnetControl = TailnetControl(
        scope = scope,
        specs = ::specs,
        users = { mapOf(currentTailnet to registry.values.count { usesBuiltInTailscale(it) }) },
        away = { settledAway.value && Alerts.enabled.value },
        changes = listOf(tailscale, profiles, registry.states.map { it.keys }.distinctUntilChanged(), settledAway, Alerts.enabled),
        read = policyStore::read,
        write = policyStore::write,
        networkReady = { network.awaitValidated(NETWORK_READY_MS) },
        teardowns = registry::pendingTeardowns,
    )

    /** The node's status while the built-in tailnet is joined. */
    val tailscaleStatus: StateFlow<TailscaleStatus> =
        combine(
            combine(nodes.registered.map { backend -> nodes[backend].status.map { backend to it } }) { it.toMap() },
            tailscale,
        ) { statuses, settings ->
            if (settings.mode == TailscaleMode.BuiltIn && settings.enabled) {
                statuses.getValue(settings.backend)
            } else {
                TailscaleStatus()
            }
        }.stateIn(scope, SharingStarted.Eagerly, TailscaleStatus())

    /** Why the joined node did not start, in the node's words; blank when it said nothing. */
    val tailnetError: StateFlow<String?> =
        combine(tailscale, control.runs) { settings, runs ->
            if (settings.mode != TailscaleMode.BuiltIn || !settings.enabled) {
                null
            } else {
                runs[settings.backend.storageKey]?.error?.ifBlank { "${settings.backend.displayName} could not start" }
            }
        }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)

    /** Whether the running account of the joined tailnet was disconnected by hand. */
    private val tailnetOff = combine(tailscale, profiles, control.policies) { settings, _, policies ->
        policies.isOff(accountOf(settings.backend))
    }

    /**
     * Where the built-in node is on its way to the network, as the home screen tells it: starting,
     * signing in, connecting, connected as a device, not running by the person's choice or because
     * nothing needs it, or why it is not. Off for the phone's own Tailscale app, which has no node
     * here. See [tailnetStage].
     */
    val tailnetStage: StateFlow<TailnetStage> =
        combine(tailscale, tailscaleStatus, tailnetError, control.runs, tailnetOff) { settings, status, error, runs, off ->
            val id = settings.backend.storageKey
            tailnetStage(
                joined = settings.mode == TailscaleMode.BuiltIn && settings.enabled,
                backendState = status.backendState,
                authUrl = status.authUrl,
                device = status.self?.name.orEmpty(),
                network = status.networkName,
                error = error,
                running = runs[id]?.running == true,
                off = off,
            )
        }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, TailnetStage.Off)

    /** The terminals of the screens that went, still being let go; see [TerminalRetirements]. */
    val retirements = TerminalRetirements(scope)

    private var networkJob: Job? = null
    private var screenSeen = false

    /** What each host does while the app is away. */
    private val backgroundStore = BackgroundStore(app)
    val background = MutableStateFlow(backgroundStore.hosts().keep(store.list().map { it.id }))

    /** The hosts let go while the app was away, which connect again when it comes back. */
    private val parked = linkedSetOf<String>()
    private var parkJob: Job? = null

    /**
     * Wi-Fi to mobile data and back: redial at once instead of waiting for the old socket to die,
     * and a tailnet node in trouble starts again. A network Android has just validated gives such a
     * node, or a start that failed on the network, another go. A host reached through the app's own
     * tailnet node rides its tunnel, which follows the phone onto the new network: it is checked and
     * kept when it answers. Direct and SSH hosts redial.
     */
    private val network: NetworkWatcher = NetworkWatcher(app, onValidated = { scope.launch { control.networkChanged() } }) {
        scope.launch {
            control.networkChanged()
            networkJob?.cancel()
            networkJob = scope.launch {
                for ((index, c) in registry.values.withIndex()) {
                    if (index > 0) delay(150)
                    if (registry.isCurrent(c)) c.session?.networkChanged(roams = usesBuiltInTailscale(c.target))
                }
            }
        }
    }.also { it.start() }

    init {
        Alerts.actions = { target, action -> onAlertAction(target, action) }
        // An alert's Mute may come on any thread: the choice changes on the main one.
        Alerts.mute = { hostId, windowId -> scope.launch { muteTab(hostId, windowId, true) } }
        Alerts.enabled.value = store.alerts()
        // The watch notification's Stop turns alerts off from outside the app; the setting follows.
        scope.launch {
            Alerts.enabled.collect { on ->
                Diagnostics.event(CONN_TAG, "alerts ${if (on) "on" else "off"}")
                store.setAlerts(on)
                registry.values.forEach { it.session?.setWatching(on) }
                // Wherever the switch was turned, the Quick Settings tile shows it.
                BackgroundTile.refresh(app)
                if (!on) {
                    Alerts.clearAll(app)
                    Alerts.unwatch(app)
                    // Stopped from the notification with no screen: nothing wants the connections or the tailnet now.
                    if (screen == null && (registry.keys.isNotEmpty() || control.runs.value.values.any { it.running })) closeWithScreen()
                }
            }
        }
        // A tailnet that needs a sign-in or stopped working while the app is away says so, once,
        // unless its notifications are off; the notification goes when that is over.
        scope.launch {
            combine(foreground, Alerts.enabled, tailnetStage, control.policies) { visible, on, stage, _ ->
                val tell = !visible && on && control.policyOf(currentTailnet).notify
                when {
                    tell && stage.linkState() == LinkState.NeedsSignIn -> true
                    tell && stage.linkState() == LinkState.Failed -> false
                    else -> null
                }
            }.distinctUntilChanged().collect { signIn ->
                val id = currentTailnet
                if (signIn == null) Alerts.settleTailnet(app, id) else Alerts.tailnetTrouble(app, id, tailscale.value.backend.displayName, signIn)
            }
        }
    }

    fun attach(screen: ConnectionScreen) {
        this.screen = screen
    }

    /**
     * The screen is gone for good (its activity finished). With background alerts off the connections
     * go with it; with them on they stay, for the watch to keep.
     */
    fun detach(screen: ConnectionScreen) {
        if (this.screen !== screen) return
        this.screen = null
        if (!Alerts.enabled.value) closeWithScreen()
    }

    /** Lets go of every connection and the tailnet node; the hosts stay remembered as connected. */
    private fun closeWithScreen() {
        parkJob?.cancel()
        parked.clear()
        registry.keys.forEach(::stop)
        control.stopAll()
        Alerts.unwatch(app)
    }

    /** Whether [hostId] is one the person has connected and not disconnected. */
    fun wanted(hostId: String): Boolean = hostId in store.connectedHosts(store.list().map { it.id })

    /** The saved hosts to connect when the app starts with a screen, in order: see [BackgroundHosts.atLaunch]. */
    fun launchHosts(last: String?, saved: List<SavedHost> = store.list()): List<SavedHost> {
        val ids = saved.map { it.id }
        return background.value.atLaunch(last, store.connectedHosts(ids), ids)
            .mapNotNull { id -> saved.firstOrNull { it.id == id } }
            // A tailnet disconnected by hand stays off, and its hosts with it, until asked for.
            .filter { !tailnetSwitchedOff(it) }
    }

    /**
     * Android started the process again for the watch, with no screen: connects the hosts that stay
     * in the background (see [BackgroundHosts.inBackground]), brings up the tailnets that are kept,
     * and says how many connections and tailnets there are.
     */
    fun restoreBackground(): Int {
        // No screen has said it is showing: the process is away.
        if (!screenSeen) {
            foreground.value = false
            settledAway.value = true
        }
        val saved = store.list()
        val ids = saved.map { it.id }
        for (id in background.value.inBackground(Alerts.enabled.value, store.connectedHosts(ids), ids)) {
            saved.firstOrNull { it.id == id }
                ?.takeIf { !tailnetSwitchedOff(it) && keptWithTailnet(it) }
                ?.let { ensureConnected(it, auto = true) }
        }
        control.begin()
        control.evaluate()
        return registry.keys.size + control.wantedUp()
    }

    /**
     * What [hostId] does while the app is away. With Always it connects now too, and at every start
     * from here on, whatever a Disconnect said.
     */
    fun setBackground(hostId: String, keep: BackgroundKeep) = setBackground(hostId, background.value.of(hostId).withKeep(keep))

    /** All of [hostId]'s background choices at once, as a settings import sets them; Always connects now too. */
    fun setBackground(hostId: String, choices: HostBackground) {
        if (!save(hostId, choices)) return
        if (choices.always && registry[hostId] == null) {
            store.find(hostId)?.takeIf { !tailnetSwitchedOff(it) }?.let { ensureConnected(it) }
            updateWatchNotification()
        }
    }

    /**
     * Mutes or unmutes tab [windowId] of [hostId] (the tab's ⋮ menu, an alert's Mute): a muted
     * tab's panes alert no more, and what they have up goes now.
     */
    fun muteTab(hostId: String, windowId: String, muted: Boolean) {
        save(hostId, background.value.of(hostId).withMuted(windowId, muted))
        if (!muted) return
        val st = registry[hostId]?.session?.state?.value ?: return
        st.views.values.flatMap { it.windows }.filter { it.id == windowId }.flatMap { it.blocks }.forEach { Alerts.settle(app, hostId, it.id) }
    }

    /** A deleted host's background choices, its muted tabs too, go with it. */
    fun forgetBackground(hostId: String) {
        save(hostId, HostBackground())
    }

    /** Keeps [choices] as [hostId]'s background choices; false when they already were. */
    private fun save(hostId: String, choices: HostBackground): Boolean {
        val next = background.value.with(hostId, choices)
        if (next == background.value) return false
        backgroundStore.setHosts(next)
        background.value = next
        return true
    }

    /** The host stays disconnected, across restarts too, until the person connects it again. */
    fun disconnect(hostId: String) {
        parked.remove(hostId)
        stop(hostId)
        remember(hostId, connected = false)
    }

    /** Ends the connection to [hostId] after the screen lets go of its terminal. */
    fun stop(hostId: String) {
        val c = registry[hostId] ?: return
        screen?.release(hostId)
        registry.remove(c, retirements[hostId])
        Alerts.clearHost(app, hostId)
    }

    /** Writes down that [hostId] is connected, or not, for the next start. */
    private fun remember(hostId: String, connected: Boolean) {
        val now = store.connectedHosts(store.list().map { it.id })
        val next = if (connected) (now + hostId).distinct() else now - hostId
        if (next != now) store.setConnectedHosts(next)
    }

    /** Whether [c] goes through the built-in node now: by the address in use, or by its own before one is. */
    fun usesBuiltInTailscale(c: HostConnection): Boolean =
        tailnetRoute(c.route.value?.viaTailnet ?: c.target.viaTailscale, tailscale.value.mode, tailscale.value.enabled) == TailnetRoute.BuiltIn

    /** Whether [host] goes through the built-in node now: by its connection's address in use, or by its own. */
    fun usesBuiltInTailscale(host: SavedHost): Boolean =
        registry[host.id]?.let { usesBuiltInTailscale(it) }
            ?: (tailnetRoute(host.viaTailscale, tailscale.value.mode, tailscale.value.enabled) == TailnetRoute.BuiltIn)

    fun probeTailnetPath(hostId: String) {
        val c = registry[hostId] ?: return
        if (!usesBuiltInTailscale(c)) return
        c.pathJob?.cancel()
        val host = c.route.value?.endpoint?.host ?: c.target.host
        c.pathJob = scope.launch {
            val path = try {
                withContext(Dispatchers.IO) { nodeFor(tailscale.value).probePath(host) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TailnetPath.Unreachable(e.message ?: "Path probe failed")
            }
            if (!registry.publishPath(c, path)) return@launch
            Diagnostics.event(CONN_TAG, "tailnet path to $host: $path")
        }
    }

    /** The hosts' names as the watch notification says them. */
    fun watchLabel(): String = registry.values.joinToString(", ") { it.target.label }

    /** Keeps the watch service running while there is anything to watch. */
    fun updateWatchNotification() {
        if (!foreground.value || !Alerts.enabled.value) return
        try {
            if (registry.values.isEmpty()) Alerts.unwatch(app) else Alerts.watch(app)
        } catch (e: Exception) {
            Diagnostics.event(CONN_TAG, "watch service start failed: ${e.message}")
        }
    }

    /**
     * Polling a screen nobody sees only drains the battery. Coming back, the session checks its
     * connection, because Android may have cut it while the app was away. The node's own paths are
     * redone only if the network changed in the meantime: they are not what Android cuts, and
     * redoing them on every return made each app switch wait for them to be found again.
     *
     * With background alerts on, a host that does not stay in the background is let go once the
     * app has been away for [PARK_MS], and connected again when it comes back.
     */
    fun setForeground(visible: Boolean) {
        val returning = visible && !foreground.value
        val leaving = !visible && foreground.value
        foreground.value = visible
        screenSeen = true
        if (visible) settledAway.value = false
        val builtInTailnet = registry.values.any { usesBuiltInTailscale(it) }
        if (leaving && builtInTailnet) nodeFor(tailscale.value).leave()
        if (returning && builtInTailnet) scope.launch(Dispatchers.IO) { nodeFor(tailscale.value).returned() }
        registry.values.forEach { it.session?.setActive(visible) }
        parkJob?.cancel()
        parkJob = null
        if (visible) unpark()
        else if (Alerts.enabled.value) parkJob = scope.launch { delay(PARK_MS); park() }
        if (visible) updateWatchNotification()
    }

    /**
     * Lets go of the connected hosts that are not kept in the background, and those whose tailnet
     * is let go (they cannot be reached without it); see [parked]. The tailnets are looked at again:
     * what they do while away applies from here.
     */
    private fun park() {
        settledAway.value = true
        val tailnetGoes = registry.values.filter { !keptWithTailnet(it.target) }.map { it.target.id }
        val ids = (background.value.toPark(registry.keys, shownHost.value) + tailnetGoes).distinct()
        if (ids.isEmpty()) return
        Diagnostics.event(CONN_TAG, "away: letting go of ${ids.size} host(s) not kept in the background")
        for (id in ids) {
            parked += id
            stop(id)
        }
        if (registry.keys.isEmpty()) Alerts.unwatch(app)
    }

    private fun unpark() {
        val ids = parked.toList()
        parked.clear()
        for (id in ids) store.find(id)?.takeIf { !tailnetSwitchedOff(it) }?.let { ensureConnected(it, auto = true) }
    }

    /**
     * Whether [host]'s tailnet was disconnected by hand, or the host is on an account its tailnet
     * does not run now: nothing connects the host on its own then.
     */
    fun tailnetSwitchedOff(host: SavedHost): Boolean = onOtherAccount(host) || tailnetOffByHand(host)

    /** Whether [host] names a tailnet account other than the one running. */
    fun onOtherAccount(host: SavedHost): Boolean =
        host.viaTailscale && host.tailnetProfile.isNotBlank() &&
            profiles.value.profileOf(tailscale.value.backend, host.tailnetProfile).id != accountOf(tailscale.value.backend)

    private fun tailnetOffByHand(host: SavedHost): Boolean = tailnetOf(host)?.let { control.isOff(it) } == true

    /** Whether [host]'s tailnet stays in the background: one let go takes its hosts with it. */
    private fun keptWithTailnet(host: SavedHost): Boolean =
        tailnetOf(host)?.let { control.policyOf(it).keep != BackgroundKeep.Off } ?: true

    /** The hosts connected through tailnet [id] now. */
    fun hostsOn(id: String): List<SavedHost> = registry.values.map { it.target }.filter { tailnetOf(it) == id }

    /**
     * Disconnects tailnet [id] by hand, and the hosts connected through it, which it gives back
     * (for the snackbar's Reconnect). It stays off until it, or a host on it, is connected again.
     */
    fun disconnectTailnet(id: String): List<SavedHost> {
        val dropped = hostsOn(id)
        dropped.forEach { disconnect(it.id) }
        control.disconnect(id)
        return dropped
    }

    /** Connects tailnet [id] by hand, and [hosts] with it (the Reconnect after a Disconnect). */
    fun connectTailnet(id: String, hosts: List<SavedHost> = emptyList()) {
        control.connect(id)
        hosts.forEach { ensureConnected(it) }
    }

    /**
     * Brings up the node of the tailnet just joined. A join is a connect by hand; the node starts
     * here, not on the first connect, so the app can hand out the login link while the person is
     * looking at the Tailnet row. [setupKey] is Netbird's, used for this one start.
     */
    fun joinTailnet(setupKey: String = "") {
        val id = currentTailnet
        control.switchOn(id)
        // Started first, so the plan finds it starting and does not start it again without the key.
        scope.launch { runCatching { control.start(id, setupKey) } }
        control.begin()
    }

    /**
     * Starts the joined node again after its start failed: the home screen's Try again. A node
     * that is running is stopped and started again ([why] says why, for the report).
     */
    fun restartTailnet(why: String? = null) {
        if (why == null) control.retry(currentTailnet) else control.restartNode(currentTailnet, why)
    }

    // What a Quick Settings tile asks of a connection. A tile is bound to a Connectable: a host or
    // the tailnet joined.

    /** Ticks whenever a host's or the tailnet's state or name may have changed, which is when a tile draws again. */
    val changes: Flow<Unit> = merge(states, tailnetStage, tailscale, profiles).map { }

    /** [item]'s state, in the words every tile shares; a tailnet that is not the one joined is off. */
    fun stateOf(item: Connectable): LinkState = when (item.kind) {
        ConnectableKind.Host -> registry[item.id]?.state.let { hostLinkState(it?.phase, it?.problem) }
        ConnectableKind.Tailnet -> if (nameOf(item) != null) tailnetStage.value.linkState() else LinkState.Off
    }

    /** [item]'s name, or null when it is gone: a host removed, a tailnet left or its backend changed. */
    fun nameOf(item: Connectable): String? = when (item.kind) {
        ConnectableKind.Host -> store.find(item.id)?.let { it.label.ifBlank { it.host } }
        ConnectableKind.Tailnet -> tailscale.value
            .takeIf { it.mode == TailscaleMode.BuiltIn && it.enabled && it.backend.storageKey == item.id }
            ?.backend?.let { tailnetLabel(it.displayName, profiles.value.activeOf(it).name, profiles.value.of(it).size) }
    }

    /** Everything a tile can be bound to: the tailnet joined, then the saved hosts. */
    fun connectables(): List<Connectable> =
        listOfNotNull(Connectable.tailnet(currentTailnet).takeIf { nameOf(it) != null }) + store.list().map { Connectable.host(it.id) }

    /** Connects [item] by hand, as its Connect does; false when it is gone. */
    fun connectItem(item: Connectable): Boolean {
        when (item.kind) {
            ConnectableKind.Host -> ensureConnected(store.find(item.id) ?: return false)
            ConnectableKind.Tailnet -> {
                if (nameOf(item) == null) return false
                connectTailnet(item.id)
            }
        }
        return true
    }

    /**
     * Tries [item] again now after a failure, as its Retry or Try again does. A host whose session
     * is still running retries it; one without is connected anew.
     */
    fun retryItem(item: Connectable) {
        when (item.kind) {
            ConnectableKind.Host -> {
                val saved = store.find(item.id) ?: return
                val connection = registry[item.id]
                if (connection != null && connection.sessionJob?.isActive == true) {
                    connection.session?.retryNow()
                } else {
                    stop(item.id)
                    ensureConnected(saved)
                }
            }
            ConnectableKind.Tailnet -> if (nameOf(item) != null) control.retry(item.id)
        }
    }

    /** Disconnects [item] by hand: a host, or the tailnet and the hosts connected through it. */
    fun disconnectItem(item: Connectable) {
        when (item.kind) {
            ConnectableKind.Host -> disconnect(item.id)
            ConnectableKind.Tailnet -> if (nameOf(item) != null) disconnectTailnet(item.id)
        }
    }

    private fun setProfiles(next: TailnetProfiles) {
        profileStore.write(next)
        profiles.value = next
    }

    /**
     * Runs account [id] on its backend's node instead of the one it runs. The hosts connected
     * through it go, and those that follow whichever account runs, or name this one, come back on it.
     */
    fun switchAccount(id: String) {
        val p = profiles.value.find(id) ?: return
        if (accountOf(p.backend) == id) return
        Diagnostics.event(CONN_TAG, "tailnet ${p.backend.storageKey}: switching account")
        val tid = p.backend.storageKey
        val dropped = if (tid == currentTailnet) hostsOn(tid) else emptyList()
        // Let go, not disconnected: they stay in the list of connected hosts.
        dropped.forEach { stop(it.id) }
        setProfiles(profiles.value.activate(id))
        control.restart(tid)
        dropped.filter { !onOtherAccount(it) }.forEach { ensureConnected(it) }
    }

    /** Adds an account to [backend] and runs it: its node starts empty and asks for a sign-in. */
    fun addAccount(backend: TailnetBackend, name: String): String {
        val id = TailnetProfiles.newId(backend, UUID.randomUUID().toString())
        setProfiles(profiles.value.add(TailnetProfile(id, backend, name)))
        switchAccount(id)
        return id
    }

    fun renameAccount(id: String, name: String) = setProfiles(profiles.value.rename(id, name))

    /**
     * The id of [backend]'s account named [name] ([first]: its first account, whatever its name),
     * added, not run, when the phone has none: a settings import. Its sign-in comes when it is used.
     */
    fun accountFor(backend: TailnetBackend, name: String, first: Boolean): String {
        findAccount(backend, name, first)?.let { return it }
        val id = TailnetProfiles.newId(backend, UUID.randomUUID().toString())
        setProfiles(profiles.value.add(TailnetProfile(id, backend, name)))
        return id
    }

    /** The id of [backend]'s account named [name] ([first]: its first account), or null when the phone has none: nothing is added. */
    fun findAccount(backend: TailnetBackend, name: String, first: Boolean): String? {
        val all = profiles.value
        // A phone whose first account was removed has the file's named one.
        if (first) all.of(backend).firstOrNull { it.isFirst }?.let { return it.id }
        return all.named(backend, name)?.id
    }

    /**
     * Makes account [id] the one its backend runs, without starting or stopping a node: a settings
     * import on a phone whose tailnet is off, so the join that follows is for that account.
     */
    fun activateAccount(id: String) {
        val p = profiles.value.find(id) ?: return
        if (accountOf(p.backend) == id) return
        setProfiles(profiles.value.activate(id))
    }

    /** Switches made by connecting a host on another account, for the home's snackbar and its Undo. */
    val accountSwitches = MutableSharedFlow<AccountSwitch>(extraBufferCapacity = 4)

    /** A switch's Undo: the account it ran before, and the hosts that went with the switch. */
    fun undoAccountSwitch(switch: AccountSwitch) {
        switchAccount(switch.from)
        switch.disconnected.forEach { ensureConnected(it) }
    }

    /** Deletes the sign-in of the account [backend] runs: Leave and forget sign-in, once it was left. */
    fun forgetSignIn(backend: TailnetBackend) {
        Diagnostics.event(CONN_TAG, "tailnet ${backend.storageKey}: forgetting the sign-in")
        control.forget(backend.storageKey, accountOf(backend))
    }

    /** Removes account [id], not the one running, and its login on the phone with it. */
    fun removeAccount(id: String) {
        val p = profiles.value.find(id) ?: return
        val next = profiles.value.remove(id)
        if (next == profiles.value) return
        control.forget(p.backend.storageKey, id)
        setProfiles(next)
        // Its hosts follow whichever account runs from now on.
        for (h in store.list().filter { it.tailnetProfile == id }) store.upsert(h.copy(tailnetProfile = ""))
    }

    /** The saved hosts that name account [id]. */
    fun hostsNaming(id: String): List<SavedHost> = store.list().filter { it.viaTailscale && it.tailnetProfile == id }

    /**
     * The tailnet route for the host dialog's Test connection: the built-in node, started as a
     * connection starts it, and its SOCKS port. It changes no setting; the node stays up, as it
     * would for the host's own connection.
     */
    suspend fun checkRoute(host: String): CheckRoute {
        val settings = tailscale.value
        if (settings.mode != TailscaleMode.BuiltIn || !settings.enabled) {
            throw CheckRouteException(CheckFailure.TailnetNotJoined, null)
        }
        val port = try {
            control.start(settings.backend.storageKey)
        } catch (e: CancellationException) {
            // The settings changed under the test: that is the node failing it, unless the test itself was stopped.
            currentCoroutineContext().ensureActive()
            throw CheckRouteException(CheckFailure.TailnetDown, e.message)
        } catch (e: Exception) {
            throw CheckRouteException(CheckFailure.TailnetDown, e.message)
        }
        val node = nodeFor(settings)
        val settled = withTimeoutOrNull(NODE_READY_MS) {
            node.status.first { it.backendState in setOf("Running", "NeedsLogin", "NeedsMachineAuth", "Stopped") }
        }?.backendState ?: node.status.value.backendState
        if (settled != "Running") throw CheckRouteException(CheckFailure.TailnetDown, settled.ifBlank { null })
        // A name the netmap does not list yet fails in the node's DNS; a connection waits as long.
        node.awaitPeer(host, PEER_READY_MS)
        return CheckRoute(socksPort = port, dialer = node.dialer)
    }

    /**
     * [target]'s connection: the one it has, or a new one. Connecting a host by hand brings its
     * tailnet back, as a Connect of the tailnet would; [auto] (a start, a host let go while away
     * coming back) leaves a tailnet disconnected by hand off.
     */
    fun ensureConnected(target: SavedHost, auto: Boolean = false): HostConnection {
        if (!auto) tailnetOf(target)?.let { id ->
            // A host on another account switches its tailnet to that account first, and says so:
            // the hosts on the account it ran go (the snackbar's Undo brings them back).
            if (onOtherAccount(target)) {
                val backend = tailscale.value.backend
                val from = accountOf(backend)
                val before = hostsOn(id)
                val to = profiles.value.profileOf(backend, target.tailnetProfile)
                switchAccount(to.id)
                val gone = before.filter { registry[it.id] == null }
                accountSwitches.tryEmit(AccountSwitch(backend.displayName, to.name, from, gone))
            }
            control.switchOn(id)
        }
        registry[target.id]?.let { return it }
        val cached = store.cachedHome(target.id).sessions
        val c = registry.add(target, cached)
        parked.remove(target.id)
        remember(target.id, connected = true)
        val previousSession = store.lastSession(target.id)
        val last = store.lastRoute(target.id)
        val routes = target.routes(last?.first, last?.second ?: 0)
        // A host with other addresses is dialed address by address; one address is the plain path below.
        if (routes.size > 1) {
            startRoutes(c, routes, cached, previousSession)
            return c
        }
        val settings = storedTailscale()
        val endpoint = target.endpoint()
        val tailnet = tailnetRoute(target.viaTailscale, settings.mode, settings.enabled)
        if (tailnet == TailnetRoute.NeedsBuiltInJoin) {
            registry.publish(c, PocketState(
                phase = Phase.Failed, endpointLabel = endpoint.label(), sessions = cached,
                problem = Problem(Trouble.TailnetNotJoined, null),
            ))
            return c
        }
        val useBuiltInTailscale = tailnet == TailnetRoute.BuiltIn
        Diagnostics.event(CONN_TAG, "connect ${endpoint.label()} tailnet=${settings.mode} ssh=${target.viaSsh}")
        registry.publish(c, PocketState(phase = Phase.Connecting, endpointLabel = endpoint.label(), sessions = cached))
        registry.startProgress(
            c,
            ConnectProgress(
                host = target.host.substringAfterLast('@'),
                viaTailnet = useBuiltInTailscale,
                step = if (useBuiltInTailscale) ConnectStep.StartTailnet else ConnectStep.Reach,
                startedAt = System.currentTimeMillis(),
            ),
        )
        c.connectJob = scope.launch {
            if (!registry.awaitPriorTeardown(c)) return@launch
            // A host on the phone's own network (or routed through an external Tailscale app) is
            // dialed directly, and the built-in node stays as it is.
            // The built-in node has to be up before Rex is dialed, because the Rex connection
            // itself is what goes through it. Joining the tailnet takes a moment on the first connect.
            val socksPort = if (useBuiltInTailscale) {
                val port = try {
                    control.start(settings.backend.storageKey)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    registry.publish(c, PocketState(
                        phase = Phase.Failed, endpointLabel = endpoint.label(), sessions = cached,
                        problem = Problem(Trouble.Tailnet, e.message),
                    ))
                    c.ready.completeExceptionally(e)
                    return@launch
                }
                // The node reports Running only once its WireGuard session is up; dialing before
                // that just gets a SOCKS failure, which looks like a broken tunnel.
                val node = nodeFor(settings)
                val settled = withTimeoutOrNull(NODE_READY_MS) {
                    node.status.first {
                        it.backendState in setOf("Running", "NeedsLogin", "NeedsMachineAuth", "Stopped")
                    }
                }
                // Running comes before the first netmap, and a MagicDNS name dialed before the
                // netmap lists that peer fails in the node's DNS: that was the SOCKS error the first
                // open showed for a moment. Waiting for the peer costs nothing once it is known.
                if (settled?.backendState == "Running") {
                    progress(c, ConnectStep.FindPeer)
                    // A node that has its device list and no such name is not going to learn it in
                    // the next ten seconds: dial soon, and let the failure say the name is unknown.
                    val wait = if (node.status.value.peersKnown) PEER_LISTED_MS else PEER_READY_MS
                    if (!node.awaitPeer(target.host, wait)) {
                        Diagnostics.event(CONN_TAG, "${target.host} is not in the netmap yet; dialing anyway")
                    }
                }
                progress(c, ConnectStep.Reach)
                port
            } else {
                0
            }
            // A node in another app (the Netbird add-on) has no proxy: it dials for the connection.
            val dialer = if (useBuiltInTailscale) nodeFor(settings).dialer else null
            val trace = { line: String -> if (BuildConfig.DEBUG) Log.i(CONN_TAG, line) }
            // The SSH tunnel is per host and outlives a reconnect attempt: only the channels under it
            // come and go. Every Rex connection of this host goes through the same route.
            val ssh = if (target.viaSsh) {
                // The secrets are opened here, off the main thread, now that a connection asks for them.
                val opened = withContext(Dispatchers.IO) { store.withSecrets(target) }
                if (opened.secretsUnreadable) {
                    // Dialing without the secret would only be refused: say what is wrong. A retry asks the keystore again.
                    Diagnostics.event(CONN_TAG, "a saved SSH secret could not be opened from the keystore")
                    registry.publish(c, PocketState(
                        phase = Phase.Failed, endpointLabel = endpoint.label(), sessions = cached,
                        problem = Problem(Trouble.SshSecretUnreadable, null),
                    ))
                    c.ready.completeExceptionally(NotReadyException("A saved SSH secret could not be opened from the keystore"))
                    return@launch
                }
                SshTunnel(
                    SshSettings(
                        host = target.host,
                        port = target.port,
                        user = target.sshUser,
                        credentials = SshCredentials(
                            password = opened.sshPassword.takeIf { it.isNotEmpty() },
                            privateKey = opened.sshPrivateKey.takeIf { it.isNotEmpty() },
                            passphrase = opened.sshPassphrase.takeIf { it.isNotEmpty() },
                        ),
                        hostKey = target.sshHostKey.takeIf { it.isNotEmpty() },
                        socksPort = socksPort,
                        dialer = dialer,
                    ),
                    trace,
                ).also { c.sshTunnel = it }
            } else {
                null
            }
            val httpFactory: () -> OkHttpClient = { ssh?.http() ?: RexClient.defaultHttp(socksPort, dialer) }
            // What `rex client ls` shows for this phone: the build's own version, never a constant.
            val clientInfo = ClientInfo(version = BuildConfig.VERSION_NAME)
            val s = PocketSession(
                endpoint,
                httpFactory = httpFactory,
                // The SSH client also carries the transport's own reason for a failure OkHttp hides.
                clientFactory = {
                    if (ssh != null) RexClient.forSsh(ssh, ClientOpen.API_REVISION, clientInfo)
                    else RexClient(httpFactory(), apiRevision = ClientOpen.API_REVISION, client = clientInfo)
                },
                // Uploads reserve a file on their own revision-11 connection, over the same route.
                uploadClientFactory = {
                    if (ssh != null) RexClient.forSsh(ssh, apiRevision = FileUpload.API_REVISION, client = clientInfo)
                    else RexClient(httpFactory(), apiRevision = FileUpload.API_REVISION, client = clientInfo)
                },
                clientOpen = ClientOpen(
                    endpoint = { endpoint },
                    httpFactory = httpFactory,
                    directory = clientOpener.directory,
                    openUrl = clientOpener::openUrl,
                    openFile = clientOpener::openFile,
                    beforeOpen = clientOpener::checkCanOpen,
                ),
                cachedSessions = cached,
                trace = trace,
                dialLimiter = registry.dialLimiter,
            )
            launchSession(c, s, previousSession)
        }
        return c
    }

    private fun launchSession(c: HostConnection, s: PocketSession, previousSession: String?) {
        c.session = s
        c.ready.complete(s)
        s.setActive(foreground.value)
        s.setWatching(Alerts.enabled.value)
        c.sessionJob = s.start(scope, previousSession)
        c.watch = scope.launch { follow(c, s) }
    }

    /**
     * Connects a host that has other addresses: one session whose dials go through [routes] in turn,
     * the host's own first (or the one that worked last, while that is recent). An address that
     * cannot be reached moves the session on to the next at once, and the tailnet node is started for
     * an address only when it is dialed. The address that connected is remembered for the next time.
     */
    private fun startRoutes(c: HostConnection, routes: List<HostRoute>, cached: List<ListedSession>, previousSession: String?) {
        val target = c.target
        val cursor = RouteCursor(routes) { route ->
            store.setLastRoute(target.id, route.key, System.currentTimeMillis())
            c.route.value = route
        }
        c.route.value = cursor.current
        Diagnostics.event(
            CONN_TAG,
            "connect ${cursor.current.endpoint.label()} with ${routes.size - 1} other addresses, " +
                "${if (cursor.current.main) "its own first" else "the last that worked first"} ssh=${target.viaSsh}",
        )
        registry.publish(c, PocketState(phase = Phase.Connecting, endpointLabel = cursor.current.endpoint.label(), sessions = cached))
        c.connectJob = scope.launch {
            if (!registry.awaitPriorTeardown(c)) return@launch
            val opened = if (target.viaSsh) {
                // The secrets are opened here, off the main thread, now that a connection asks for them.
                withContext(Dispatchers.IO) { store.withSecrets(target) }
            } else {
                target
            }
            if (opened.secretsUnreadable) {
                // Dialing without the secret would only be refused: say what is wrong. A retry asks the keystore again.
                Diagnostics.event(CONN_TAG, "a saved SSH secret could not be opened from the keystore")
                registry.publish(c, PocketState(
                    phase = Phase.Failed, endpointLabel = cursor.current.endpoint.label(), sessions = cached,
                    problem = Problem(Trouble.SshSecretUnreadable, null),
                ))
                c.ready.completeExceptionally(NotReadyException("A saved SSH secret could not be opened from the keystore"))
                return@launch
            }
            val trace = { line: String -> if (BuildConfig.DEBUG) Log.i(CONN_TAG, line) }
            // Every SSH address is checked against the one host key the person confirmed for the host.
            val dialer = HostDialer(
                cursor,
                sshSettings = { route, via ->
                    if (!route.endpoint.viaSsh) null
                    else SshSettings(
                        host = route.endpoint.host,
                        port = route.endpoint.port,
                        user = route.endpoint.sshUser.orEmpty(),
                        credentials = SshCredentials(
                            password = opened.sshPassword.takeIf { it.isNotEmpty() },
                            privateKey = opened.sshPrivateKey.takeIf { it.isNotEmpty() },
                            passphrase = opened.sshPassphrase.takeIf { it.isNotEmpty() },
                        ),
                        hostKey = target.sshHostKey.takeIf { it.isNotEmpty() },
                        socksPort = via.socksPort,
                        dialer = via.dialer,
                    )
                },
                trace = trace,
            ).also { c.dialer = it }
            // What `rex client ls` shows for this phone: the build's own version, never a constant.
            val clientInfo = ClientInfo(version = BuildConfig.VERSION_NAME)
            val s = PocketSession(
                target.mainRoute().endpoint,
                httpFactory = dialer::http,
                clientFactory = { dialer.client(ClientOpen.API_REVISION, clientInfo) },
                // Uploads reserve a file on their own revision-11 connection, over the same address.
                uploadClientFactory = { dialer.client(FileUpload.API_REVISION, clientInfo) },
                clientOpen = ClientOpen(
                    endpoint = { cursor.current.endpoint },
                    httpFactory = dialer::http,
                    directory = clientOpener.directory,
                    openUrl = clientOpener::openUrl,
                    openFile = clientOpener::openFile,
                    beforeOpen = clientOpener::checkCanOpen,
                ),
                routes = cursor,
                prepare = { route ->
                    c.route.value = route
                    Diagnostics.event(CONN_TAG, "dial ${route.endpoint.label()} (${routes.indexOf(route) + 1} of ${routes.size})")
                    dialer.setVia(route, readyTailnetFor(route))
                },
                cachedSessions = cached,
                trace = trace,
                dialLimiter = registry.dialLimiter,
            )
            launchSession(c, s, previousSession)
        }
    }

    /**
     * Readies the tailnet for [route] as a connection does for its host, and returns the node's
     * SOCKS port and dialer, or none for an address on the phone's own network. A failure is the
     * problem of the connection, which then moves on to the next address.
     */
    private suspend fun readyTailnetFor(route: HostRoute): RouteVia {
        val settings = storedTailscale()
        when (tailnetRoute(route.viaTailnet, settings.mode, settings.enabled)) {
            TailnetRoute.Direct -> return RouteVia()
            TailnetRoute.NeedsBuiltInJoin -> throw ProblemException(Problem(Trouble.TailnetNotJoined, null))
            TailnetRoute.BuiltIn -> Unit
        }
        val port = try {
            control.start(settings.backend.storageKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ProblemException(Problem(Trouble.Tailnet, e.message))
        }
        val node = nodeFor(settings)
        val settled = withTimeoutOrNull(NODE_READY_MS) {
            node.status.first {
                it.backendState in setOf("Running", "NeedsLogin", "NeedsMachineAuth", "Stopped")
            }
        }
        if (settled?.backendState == "Running" && !node.awaitPeer(route.endpoint.host, PEER_READY_MS)) {
            Diagnostics.event(CONN_TAG, "${route.endpoint.host} is not in the netmap yet; dialing anyway")
        }
        return RouteVia(port, node.dialer)
    }

    private suspend fun follow(c: HostConnection, s: PocketSession) = coroutineScope {
        val hostId = c.target.id
        // The node's view of the host can change while the connection waits to retry - it signs in,
        // the device comes online - so the problem is told again on either.
        launch {
            combine(s.state, tailscaleStatus) { st, _ -> st }.collect { st ->
                registry.publish(c, explained(st, c))
                // Rex answered the connection: the host was reached, and what is left is its sessions.
                // (OkHttp's own socket events cannot tell: a WebSocket call drops its event listener.)
                if (st.clientId != null && st.phase != Phase.Live) progress(c, ConnectStep.OpenRex)
                if (st.phase == Phase.Live) {
                    registry.endProgress(c)?.let { p ->
                        Diagnostics.event(CONN_TAG, "connected in ${System.currentTimeMillis() - p.startedAt}ms: " + p.took.joinToString { "${it.first} ${it.second}ms" })
                    }
                }
            }
        }
        launch {
            s.state.filter { it.phase == Phase.Live }
                .distinctUntilChanged { a, b ->
                    a.sessions == b.sessions && a.views == b.views && a.viewsRefreshed == b.viewsRefreshed
                }
                .map { store.cachedHome(hostId).refreshed(it) }
                .distinctUntilChanged()
                .collect { store.setCachedHome(hostId, it) }
        }
        launch {
            s.state.first { it.phase == Phase.Live }
            delay(PATH_SETTLE_MS)
            probeTailnetPath(hostId)
        }
        if (BuildConfig.DEBUG) launch { logConnection(s) }
        launch { raiseAlerts(c, s) }
        launch(Dispatchers.Default) { raiseProgress(c, s) }
        launch { followDeskLooks(c, s) }
        launch { s.signals.collect { onSignal(c, s, it) } }
    }

    /** Moves the connection of [c] on to [step], and notes how long the step before it took. */
    private fun progress(c: HostConnection, step: ConnectStep) {
        val next = registry.advance(c, step, System.currentTimeMillis()) ?: return
        Diagnostics.event(CONN_TAG, "connect step $step after ${next.took.last().first} ${next.took.last().second}ms")
    }

    /**
     * The connection's state with its problem told from what the tailnet node knows, for a host
     * reached through the built-in node: an offline device, a name the tailnet does not have, a port
     * nothing listens on, a node that needs a sign-in. See [explainTailnetProblem].
     */
    private fun explained(st: PocketState, c: HostConnection): PocketState {
        val problem = st.problem ?: return st
        if (!usesBuiltInTailscale(c) || st.phase == Phase.Live) return st
        val target = c.target
        val status = tailscaleStatus.value
        val host = target.host.substringAfterLast('@')
        val dial = runCatching { nodeFor(tailscale.value).dialError(host) }.getOrNull()
        val better = explainTailnetProblem(problem, host, target.port, status.backendState, status.peers, status.peersKnown, dial)
        return if (better == problem) st else st.copy(problem = better)
    }

    /**
     * Turns the panes' status into alerts, one notification per pane (see [me.leaver.rexpocket.core.AlertPlanner]).
     * Every change is noted, so a request already on screen is not news later; only one that
     * arrives while the app is away is raised. An alert goes once its pane stops waiting, or once
     * the person opens that pane.
     */
    private suspend fun raiseAlerts(c: HostConnection, s: PocketSession) {
        val hostId = c.target.id
        combine(s.state, shownHost, foreground, alertOnFinished, alertPrefs) { st, shown, visible, onFinished, prefs ->
            AlertEvaluation(st, shown == hostId, visible, onFinished, prefs)
        }.collect { (st, shown, visible, onFinished, prefs) ->
            if (!registry.isCurrent(c)) return@collect
            if (st.phase != Phase.Live) {
                // The last notification is not a current status while this host is offline.
                Alerts.clearHost(app, hostId)
                return@collect
            }
            val known = st.views.values.flatMap { it.allBlocks() }.map { it.id }.toSet()
            val completeViews = st.sessions.all { it.id in st.views }
            val absent = st.statusKnown + if (completeViews) c.alerts.pendingBlocks() - known else emptySet()
            // System notifications are background-only.
            val away = !visible && Alerts.enabled.value
            val moves = c.alerts.status(st.blockStatus.filterKeys { it in known }, away, prefs, absent, onFinished)
            for (move in moves) apply(st, c.target, move)
            if (shown && visible) {
                shownPane(st)?.let { (_, block) ->
                    c.alerts.seen(block)
                    seen(hostId, block, st)
                }
            }
        }
    }

    /**
     * Progress bars as notifications while away, when asked for (off by default): one per tab with
     * a bar, changed as the bar moves - at most once a second, as Android drops updates that come
     * faster - and gone with the bar, when its tab is muted, or when the app is back. It runs off
     * the main thread, so the wait between two changes is the clock's and holds up nothing.
     */
    private suspend fun raiseProgress(c: HostConnection, s: PocketSession) {
        val hostId = c.target.id
        val posted = HashMap<String, ProgressNote>()
        combine(s.state, foreground, Alerts.enabled, alertPrefs, background) { st, visible, on, prefs, bg ->
            if (visible || !on || !prefs.progress || st.phase != Phase.Live) {
                emptyMap()
            } else {
                progressNotes(c.target, st).filter { !bg.of(hostId).mutes(it.windowId) }.associateBy { Alerts.progressTag(hostId, it.windowId) }
            }
        }.distinctUntilChanged().conflate().collect { want ->
            if (!withContext(Dispatchers.Main.immediate) { registry.isCurrent(c) }) return@collect
            for ((tag, note) in posted.entries.toList()) {
                if (tag !in want) {
                    Alerts.clearProgress(app, hostId, note.windowId)
                    posted.remove(tag)
                }
            }
            for ((tag, note) in want) {
                if (posted[tag] != note) {
                    Alerts.progress(app, note)
                    posted[tag] = note
                }
            }
            delay(PROGRESS_NOTE_MS)
        }
    }

    /** The progress notifications [st]'s tabs with a bar want, named as the home names a tab. */
    private fun progressNotes(target: SavedHost, st: PocketState): List<ProgressNote> =
        tabsWithProgress(st.views.values, st.progress).mapNotNull { tab ->
            val view = st.views[tab.sessionId] ?: return@mapNotNull null
            val window = view.windows.firstOrNull { it.id == tab.windowId } ?: return@mapNotNull null
            val name = if (!GENERATED_WINDOW_LABEL.matches(window.label)) {
                window.label
            } else {
                st.titles[tab.blockId] ?: st.programs[tab.blockId] ?: app.getString(R.string.tab_number, view.windows.indexOf(window) + 1)
            }
            ProgressNote(AlertTarget(target.id, tab.sessionId, tab.blockId), tab.windowId, "$name · ${view.label}", target.label, tab.progress)
        }

    /**
     * What a desk looked at is seen here too: marked, and its notification goes. A pane that was
     * read and has no report any more loses its mark, so the same report coming again is news.
     */
    private suspend fun followDeskLooks(c: HostConnection, s: PocketSession) {
        val hostId = c.target.id
        s.state.collect { st ->
            if (!registry.isCurrent(c)) return@collect
            for ((block, deskMark) in st.deskSeen) {
                val mine = marks.seen.value[HomeMarks.key(hostId, block)]
                val records = st.records[block].orEmpty()
                // Only the reports the desk saw: a child that finished after it looked is news still.
                if (records.any { markCovers(deskMark, it) && !markCovers(mine, it) }) seen(hostId, block, st, only = deskMark)
            }
            if (st.phase == Phase.Live) {
                val gone = st.statusKnown.filterTo(HashSet()) { it !in st.blockStatus }
                marks.prune(hostId) { it !in gone }
            }
        }
    }

    /** A planned move, done: a notification taken down, or put up. */
    private fun apply(st: PocketState, target: SavedHost, move: AlertMove, message: String? = null) {
        when (move) {
            is AlertMove.Cancel -> Alerts.settle(app, target.id, move.block)
            // A muted tab's panes say nothing, however they are told: the tab's ⋮ menu, an alert's Mute.
            is AlertMove.Post -> if (!background.value.of(target.id).silences(move, st.views.values)) {
                alertFor(st, target, move, message)?.let { Alerts.raise(app, it) }
            }
        }
    }

    /** A bell or a desktop notification a pane's program sent. */
    private fun onSignal(c: HostConnection, s: PocketSession, signal: PaneSignal) {
        if (!registry.isCurrent(c)) return
        val st = s.state.value
        val prefs = alertPrefs.value
        val away = !foreground.value && Alerts.enabled.value
        when (signal) {
            is PaneSignal.Bell -> {
                val onScreen = foreground.value && shownHost.value == c.target.id && shownPane(st)?.second == signal.blockId
                when (c.alerts.bell(signal.blockId, onScreen, away, prefs)) {
                    BellMove.Vibrate -> Alerts.buzz(app)
                    BellMove.Notify -> apply(st, c.target, AlertMove.Post(signal.blockId, AlertKind.Message, loud = true, bell = true), app.getString(R.string.alerts_bell))
                    BellMove.Nothing -> Unit
                }
            }
            is PaneSignal.Note -> {
                val move = c.alerts.message(signal.blockId, away, prefs) ?: return
                apply(st, c.target, move, noteText(signal.title, signal.body) ?: return)
            }
        }
    }

    /**
     * The person is looking at [block] of [hostId]: whatever its notification said, they see it now.
     * Every report of the pane in [st] is marked seen, or, with [only], those that mark covers
     * (what a desk saw).
     */
    private fun seen(hostId: String, block: String, st: PocketState, only: String? = null) {
        Alerts.settle(app, hostId, block)
        val records = st.records[block] ?: return
        val looked = if (only == null) records else records.filter { markCovers(only, it) }
        val key = HomeMarks.key(hostId, block)
        val next = mergeMarks(marks.seen.value[key], seenMark(looked), records) ?: return
        marks.mark(mapOf(key to next))
    }

    /** The alert a planned post is, in the person's words: [message] says it when there is one, else the pane's status does. */
    private fun alertFor(st: PocketState, target: SavedHost, move: AlertMove.Post, message: String? = null): Alert? {
        val block = move.block
        val record = st.blockStatus[block]
        val view = st.views.values.firstOrNull { v -> v.allBlocks().any { it.id == block } } ?: return null
        val info = view.allBlocks().first { it.id == block }
        val name = paneTitle(info, record, st.programs[block])
        val text = message ?: run {
            record ?: return null
            val word = statusWordRes(record)?.let { app.getString(it) } ?: app.getString(R.string.alerts_failed)
            alertText(word, record.msg)
        }
        return Alert(
            target = AlertTarget(target.id, view.sessionId, block),
            title = "$name · ${view.label}",
            text = text,
            host = target.label,
            kind = move.kind,
            loud = move.loud,
            reply = replyOffered(move.kind, record),
            // Ctrl+C means something to a program that is working or waiting.
            interrupt = record?.state == "working" || record?.state == "blocked",
            answer = answerStamp(move.kind, message, record),
            choices = quickReplies.value.choices(),
            windowId = view.windows.firstOrNull { w -> w.blocks.any { it.id == block } }?.id,
        )
    }

    /**
     * A notification's Reply, Interrupt, Approve or Deny, sent on the connection to the host it came
     * from: a connection that is redialing is given [ACTION_CONNECT_MS] to come back.
     */
    private suspend fun onAlertAction(target: AlertTarget, action: AlertAction): AlertOutcome {
        val c = withContext(Dispatchers.Main.immediate) { registry[target.hostId] }
        val s = c?.session
        val outcome = when {
            s == null -> AlertOutcome.NotSent
            else -> {
                s.retryNow()
                if (withTimeoutOrNull(ACTION_CONNECT_MS) { s.state.first { it.phase == Phase.Live } } == null) {
                    AlertOutcome.NotSent
                } else {
                    when (action) {
                        is AlertAction.Reply -> s.replyTo(target.sessionId, target.blockId, action.text).outcome()
                        AlertAction.Interrupt -> s.interrupt(target.sessionId, target.blockId).outcome()
                        is AlertAction.Answer -> when (s.answerPrompt(target.sessionId, target.blockId, action.stamp, action.approve)) {
                            PromptAnswer.Sent -> AlertOutcome.Sent
                            PromptAnswer.Changed -> AlertOutcome.Changed
                            PromptAnswer.NotSent -> AlertOutcome.NotSent
                        }
                    }
                }
            }
        }
        val what = when (action) {
            is AlertAction.Reply -> "reply"
            AlertAction.Interrupt -> "interrupt"
            is AlertAction.Answer -> if (action.approve) "approve" else "deny"
        }
        Diagnostics.event(CONN_TAG, "alert $what: $outcome")
        if (outcome == AlertOutcome.Sent) c?.alerts?.seen(target.blockId)
        return outcome
    }

    private fun Boolean.outcome() = if (this) AlertOutcome.Sent else AlertOutcome.NotSent

    /** Connection diagnostics for `adb logcat -s RexPocketConn`: each phase change, and how long the first live state took. */
    private suspend fun logConnection(s: PocketSession) {
        val startedAt = SystemClock.elapsedRealtime()
        var timedLive = false
        s.state.map { it.phase to it.problem }.distinctUntilChanged().collect { (phase, problem) ->
            Log.i(CONN_TAG, "phase=$phase problem=${problem ?: "-"}")
            if (!timedLive && phase == Phase.Live) {
                timedLive = true
                Log.i(CONN_TAG, "first live after ${SystemClock.elapsedRealtime() - startedAt}ms")
            }
        }
    }

    /** Stops everything this holds: for a test's new Application, and nothing else. */
    private fun close() {
        registry.keys.toList().forEach(::stop)
        network.stop()
        Alerts.mute = null
        Alerts.actions = null
        scope.cancel()
    }

    companion object {
        @Volatile private var instance: Connections? = null

        /**
         * The process's connections. A process has one Application, so this makes them once; only
         * a test, where Robolectric makes an Application per test, gets a new set for its own.
         */
        @Synchronized
        fun of(app: Application): Connections {
            val existing = instance
            if (existing != null && existing.app === app) return existing
            existing?.close()
            return Connections(app).also { instance = it }
        }
    }
}

/**
 * Connecting a host on another account switched [network] to account [account] (named); [from] is
 * the account it ran before, and [disconnected] the hosts on it that went with the switch.
 */
data class AccountSwitch(val network: String, val account: String, val from: String, val disconnected: List<SavedHost>)

private fun SavedHost.endpoint(): Endpoint = Endpoint(host, port, plaintext, sshUser = sshUser.takeIf { it.isNotBlank() })

/**
 * Runs a session's teardown after whatever started it is gone. The disown it waits for is one
 * round trip with a time limit, so nothing here outlives the process by more than that.
 */
internal val teardown = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** How long after a connection goes live the path is measured: Tailscale needs a moment to go direct. */
private const val PATH_SETTLE_MS = 3_000L

/** The least time between two changes to the progress notifications. */
private const val PROGRESS_NOTE_MS = 1_000L

/** How long the app is away before the hosts that do not stay in the background are let go. */
private const val PARK_MS = 60_000L

/** How long a connection waits for the tailnet node to come up before dialing anyway. */
internal const val NODE_READY_MS = 30_000L

/** How long a tailnet node that follows no network by itself waits for the network Android has validated before it starts. */
internal const val NETWORK_READY_MS = 5_000L

/** How long a running node may take to list the host as a peer before it is dialed anyway. */
private const val PEER_READY_MS = 10_000L

/** How long a notification's Reply or Interrupt waits for a connection that is redialing. */
private const val ACTION_CONNECT_MS = 6_000L
/** How long a connection waits for a host its node's device list does not have: a device added a moment ago. */
private const val PEER_LISTED_MS = 2_000L

private data class AlertEvaluation(
    val state: PocketState,
    val shown: Boolean,
    val visible: Boolean,
    val alertOnFinished: Boolean,
    val prefs: AlertPrefs,
)
