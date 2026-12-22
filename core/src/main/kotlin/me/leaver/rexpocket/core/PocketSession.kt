package me.leaver.rexpocket.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.URISyntaxException
import java.util.concurrent.atomic.AtomicReference

enum class Phase { Idle, Connecting, Live, Reconnecting, Failed }

data class TermSize(val cols: Int, val rows: Int, val cellWidthPx: Int, val cellHeightPx: Int)

data class WorkingDirectory(val path: String, val home: String? = null) {
    val displayPath: String
        get() {
            val root = home?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return path
            return if (path == root || path.startsWith("$root/")) "~${path.removePrefix(root)}" else path
        }
}

/** A pane's output as text; [cut] when it was longer than asked for and only its newest part is here. */
data class PaneText(val text: String, val cut: Boolean)

data class PocketState(
    val phase: Phase = Phase.Idle,
    /** host:port of the server this state belongs to, shown while connecting. */
    val endpointLabel: String = "",
    /** True when the server accepted our reconnect token and kept the session. */
    val resumed: Boolean = false,
    /** Why the connection is not live right now; kept while the next attempt runs, cleared once live. */
    val problem: Problem? = null,
    /** The last action that failed while the connection was fine; the UI shows it for a moment. */
    val notice: Notice? = null,
    val clientId: String? = null,
    val sessions: List<ListedSession> = emptyList(),
    val activeSessionId: String? = null,
    val view: SessionView? = null,
    val views: Map<String, SessionView> = emptyMap(),
    /** Views confirmed by the current connection. Other views are display-only during recovery. */
    val viewsRefreshed: Set<String> = emptySet(),
    /**
     * What each pane's program says it is doing, summed up in Rex's Activity order (see
     * [summarizeStatus]); kept current by Rex's events.
     */
    val blockStatus: Map<String, ProgramRecord> = emptyMap(),
    /**
     * Every record of each pane, as Rex lists them: root first, each parent before its children.
     * Rex sums nothing up; [blockStatus] is the phone's summary of these, and the home decides
     * Running and Needs you from all of them ([tabAttention]).
     */
    val records: Map<String, List<ProgramRecord>> = emptyMap(),
    /**
     * The panes with a program at work or waiting: any record `working` or `blocked`, whatever the
     * summary shows. A pane whose child record is done while its root still works is both done in
     * [blockStatus] and busy here.
     */
    val busy: Set<String> = emptySet(),
    /**
     * When each pane's summarized state began, in [System.currentTimeMillis] time: the `updated_at`
     * Rex stamps on the record that speaks for the pane (no later than now, as clocks differ), or,
     * from a Rex that sends none, when the phone saw the change.
     */
    val statusSince: Map<String, Long> = emptyMap(),
    /**
     * Done and failed panes a desk looked at, by pane, with the [seenMark] of the reports it saw: an
     * inference from what Rex tells, as Rex keeps no seen state of its own. See [PocketSession]'s
     * `noteDeskLooks`.
     */
    val deskSeen: Map<String, String> = emptyMap(),
    /** The working directory of each pane, including tabs that are not open on the phone. */
    val directories: Map<String, WorkingDirectory> = emptyMap(),
    /** What each pane runs, by name - an agent such as `pi`, an editor, or a shell. */
    val programs: Map<String, String> = emptyMap(),
    /** The title each pane's program set, such as `π - rexpocket`; absent until one is set. */
    val titles: Map<String, String> = emptyMap(),
    /**
     * Each pane's progress bar, as its program reported it with OSC 9;4 and Rex forwarded it
     * (`progress_report`). Rex has no way to read one back, so a pane shows a bar only from the
     * first report this connection hears; it goes when the program removes it, exits, the pane
     * closes, or no report has come for [PROGRESS_STALE_MS].
     */
    val progress: Map<String, PaneProgress> = emptyMap(),
    /** True while Rex has the shown pane at this phone's size: this phone is the one controlling it. */
    val owning: Boolean = false,
    /** True after the pane was handed back to the desktop, so taking it again has to be asked for. */
    val released: Boolean = false,
    /**
     * The pane the phone showed, closed by someone else: the desktop, another client, or its program
     * exiting. The screen says so in its place until the person moves on; see [ClosedPane].
     */
    val closed: ClosedPane? = null,
    /** Pane status RPCs that completed for this control connection, including empty status. */
    val statusKnown: Set<String> = emptySet(),
    /** Palette-visible actions exposed by the server (`client.keymap`), such as Lua plugins like Leaf. */
    val serverActions: List<ServerAction> = emptyList(),
    /** Open `rex.ui` prompts waiting for an answer from this or another connected Rex app. */
    val pendingPrompts: List<ServerPrompt> = emptyList(),
) {
    /** True once the current live connection has confirmed this session's tab/pane view. */
    fun hasFreshView(id: String): Boolean = phase == Phase.Live && id in viewsRefreshed

    val workingDirectory: WorkingDirectory? get() = view?.focusedBlock()?.id?.let { directories[it] }
    val pwd: String? get() = workingDirectory?.path
    val pendingPrompt: ServerPrompt? get() = pendingPrompts.firstOrNull()
}

/**
 * A pane that was on the phone's screen and is gone from its session. [tabClosed] is true when its
 * whole tab went with it. The view has already moved to what Rex shows instead; the screen holds
 * that back, so nobody types into a pane they did not pick, until the person moves on.
 */
data class ClosedPane(
    val sessionId: String,
    val blockId: String,
    val tabClosed: Boolean,
    /** How its program ended, when that is what closed it; null when it was closed on another device. */
    val exit: PaneExit? = null,
)

/**
 * Rex's `terminal.child_exited` for a pane: the program's exit [code] (-1 when it has none, as when
 * a signal ended it) and Rex's words for a failure, such as `exit status 3`.
 */
data class PaneExit(val code: Int, val error: String?)

/**
 * A program in a pane calling for the person outside its status: its bell (`terminal.bell`), or a
 * desktop notification it asked for with OSC 9 or OSC 777 (`terminal.desktop_notification`; OSC 9
 * has no title, which Rex sends as ""). Both are as the program wrote them: untrusted text.
 */
sealed interface PaneSignal {
    val sessionId: String
    val blockId: String

    data class Bell(override val sessionId: String, override val blockId: String) : PaneSignal

    data class Note(override val sessionId: String, override val blockId: String, val title: String, val body: String) : PaneSignal
}

/**
 * Phone-side session: bootstrap, sidebar model, and a polled VT screen.
 * Owning the focused block makes Rex use this client's size, the same way a
 * phone client takes the pane while it is on screen. Leaving disowns it.
 */
class PocketSession(
    /** The host's address; with [routes], only what is shown until the first dial. */
    private val mainEndpoint: Endpoint,
    /** The list this host had last time, shown until the live one arrives with the bootstrap. */
    cachedSessions: List<ListedSession> = emptyList(),
    /** The app's own Tailscale inbound, when a terminal stream has to go through it like the control one. */
    private val socksPort: Int = 0,
    /** Diagnostics for the terminal stream and the calls a pane waits on; silent by default. */
    private val trace: (String) -> Unit = {},
    /** Every Rex connection of this host: direct, through the tailnet, or through SSH. */
    private val httpFactory: () -> OkHttpClient = { RexClient.defaultHttp(socksPort) },
    /** Uploads speak API revision 11 on their own connection, independently of the live one's revision. */
    private val uploadClientFactory: () -> RexClient = { RexClient(httpFactory(), apiRevision = FileUpload.API_REVISION) },
    /** Optional shared cap on simultaneous control handshakes across monitored hosts. */
    private val dialLimiter: Semaphore? = null,
    /** How long a progress bar stays without a new report; see [PocketState.progress]. */
    private val progressStaleMs: Long = PROGRESS_STALE_MS,
    /**
     * The wait between connection attempts: ends after the given milliseconds or when the channel
     * gets a signal (retry now, a network change, the screen coming back), and says whether it was
     * woken. Tests replace it to see how long the waits are without sitting through them.
     */
    private val waitToRetry: suspend (Long, ReceiveChannel<Unit>) -> Boolean = { ms, wake ->
        withTimeoutOrNull(ms) { wake.receive() } != null
    },
    /** The time a state change is stamped with; a test's own clock in tests. */
    private val clock: () -> Long = System::currentTimeMillis,
    /** How often, on screen, the panes of sessions whose status events may not come are read again. */
    private val statusSweepMs: Long = STATUS_SWEEP_MS,
    /** How often the control connection is checked with a quick call while the screen is on. */
    private val livenessEveryMs: Long = LIVENESS_EVERY_MS,
    /** How long that check waits for an answer, or for anything else from the host, before it gives up. */
    private val livenessTimeoutMs: Long = LIVENESS_CHECK_MS,
    /** What `rex open` on the desk asks of this phone: a URL or a downloaded file, opened here. */
    private val clientOpen: ClientOpen? = null,
    /**
     * The host's addresses, when it has others to try: each dial uses the cursor's current one, and
     * one that could not be reached moves it on at once. The factories read the same cursor.
     */
    private val routes: RouteCursor? = null,
    /** Readies what a [HostRoute] needs before it is dialed (the tailnet node); throws when it cannot. */
    private val prepare: suspend (HostRoute) -> Unit = {},
    private val clientFactory: () -> RexClient = {
        RexClient(httpFactory(), apiRevision = if (clientOpen == null) SERVER_ACTIONS_API_REVISION else ClientOpen.API_REVISION)
    },
) {
    /** The address in use now. */
    private val endpoint: Endpoint get() = routes?.current?.endpoint ?: mainEndpoint

    private val _state = MutableStateFlow(PocketState(sessions = cachedSessions))
    val state: StateFlow<PocketState> = _state

    private val _signals = MutableSharedFlow<PaneSignal>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Every pane's bells and desktop notifications, from any session; what to do with them is the app's. */
    val signals: SharedFlow<PaneSignal> = _signals

    private val clientRef = AtomicReference<RexClient?>(null)
    private val sizeSync = PaneSizeSync()
    /** Who owns each pane, as Rex's `block_owner_changed` events report it. */
    private val paneOwners = BlockOwnership()
    private var ownedBlock: String? = null
    // A recorded claim is not necessarily acknowledged by Rex.
    private var claimConfirmed = false
    /** Session [ownedBlock] lives in; it can differ from the active one right after a switch. */
    private var ownedSession: String? = null
    /**
     * The pane this phone has been showing since the person last chose it. A connection coming
     * back is not a new showing: a desktop that took the pane meanwhile keeps it. Choosing a pane,
     * or leaving the terminal, ends the showing, and showing it again takes it as always.
     */
    @Volatile private var shownPane: Pair<String, String>? = null
    /** The panes a [watchPane] flow is collecting: the terminal screen is on one of them. */
    private val watchedPanes: MutableSet<Pair<String, String>> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /**
     * The panes the user handed back to the desktop. A release belongs to the pane, not to the
     * screen: showing that pane again, in this session or another one, must not take it back. Only
     * Take over, closing the pane or the connection ends it.
     */
    private val releasedBlocks: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Serializes owning and disowning, so a release cannot be undone by a take that is in flight. */
    private val ownership = Mutex()
    // Layout creation and user key bindings may create claims other than the explicit pane.
    // Guard this set with ownership; it belongs to the current control connection.
    private val possibleImplicitClaims = mutableSetOf<String>()
    // client.key can execute configured Lua, which is not limited to the key's session.
    // This flag is protected by ownership and remains set until the client is swept or abandoned.
    private var possibleScriptClaims = false

    /**
     * The pane a new tab or split of this phone made, as (session, pane), from Rex's answer until
     * the view that shows it is in. Rex made it this phone's; a claim on another pane of that
     * session meanwhile (the pane on screen before, still being taken) would sweep the session's
     * claims and take the new pane's with them, which the phone, already showing it as its own,
     * would then read as its own let-go. Set under [ownership].
     */
    @Volatile private var arriving: Pair<String, String>? = null

    // Serialize structural snapshots and event application on this host only. Other hosts have
    // independent locks. A delayed attach/view cannot resurrect a session removed by an event.
    private val structure = Mutex()
    private val attachSequences = mutableMapOf<String, Long>()
    private var listSequence: Long? = null

    private val keymapMutex = Mutex()
    @Volatile private var keymapHash: String? = null
    @Volatile private var keymapInstanceId: String? = null
    private val promptJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    private fun covered(sid: String, seq: Long?, membership: Boolean = false): Boolean {
        if (seq == null) return false
        return (attachSequences[sid]?.let { seq <= it } == true) ||
            (membership && listSequence?.let { seq <= it } == true)
    }

    private fun rememberAttachSequence(sid: String, seq: Long?) {
        if (seq != null) attachSequences[sid] = maxOf(attachSequences[sid] ?: Long.MIN_VALUE, seq)
    }

    /**
     * Each pane's status records and directory as Rex last reported them. Rex sends a change as an
     * event, so a pane is read once and then followed; [statusRead] remembers which ones were.
     */
    private val statusLock = Any()
    private val statusRecords = mutableMapOf<String, Map<String, ProgramRecord>>()
    private val pwds = mutableMapOf<String, String>()
    private val processCwds = mutableMapOf<String, String>()
    private val processHomes = mutableMapOf<String, String>()
    private val foregrounds = mutableMapOf<String, String>()
    private val titleOf = mutableMapOf<String, String>()

    /** Each pane's progress bar with the count of the report it came from, which its stale timer checks. */
    private val progressOf = mutableMapOf<String, Pair<PaneProgress, Long>>()
    private var progressReports = 0L
    private val statusRead: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** When each pane's summarized state began, as far as the phone saw it; see [PocketState.statusSince]. */
    private val sinceOf = mutableMapOf<String, Long>()

    /**
     * The pane the phone shows in each session. Rex has one active tab and pane per session for all
     * its clients, so following Rex's choice made the phone jump wherever the desktop went, and the
     * desktop jump wherever the phone went - each then took the pane the other was on. The phone's
     * place is its own; Rex's focus is left to the desktop.
     */
    private val places = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * The last `child_exited` of each pane, and when it came (in [System.nanoTime]). Rex sends it
     * before the pane's `block_closed` (and its tab's `window_closed`), so the closed note can say
     * the program exited.
     */
    private val exits = java.util.concurrent.ConcurrentHashMap<String, Pair<PaneExit, Long>>()

    /**
     * Panes this phone is closing itself. Their going is what was asked for, so the screen moves on
     * to what is left rather than saying the pane was closed.
     */
    private val closingHere: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private class PendingActionFocus(val existingBlocks: Set<String>, val expiresAtNanos: Long? = null)

    /** Tracks a server action in flight (or just finished) so a pane it spawns becomes the phone's place. */
    private val pendingActionFocus = java.util.concurrent.ConcurrentHashMap<String, PendingActionFocus>()

    private class StatusReadUpdates {
        val events = mutableSetOf<String>()
        val programRecordIds = mutableSetOf<String>()
        var processCwdChanged = false
    }

    /** During a read, each event replaces only the fields it updated. */
    private val reportedDuringRead = mutableMapOf<String, StatusReadUpdates>()

    /**
     * Sessions whose program status this connection hears of as events: the ones it attached
     * (`session.bootstrap`'s and each `session.attach`), and any a status event came from. Rex's
     * guide says `event_scope` `all` brings every session's block events, and a Linux Rex does; on
     * a person's Mac the phone heard only the sessions it had opened. The panes of every other
     * session are read again on a timer ([sweepStatus]). Both start empty with each connection.
     */
    private val attachedSessions: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val heardStatusFrom: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Wakes the status reader when a pane it has not read yet comes into view. */
    private val statusWake = Channel<Unit>(Channel.CONFLATED)

    private var preferred: String? = null
    // The runner and terminal retirement can race with a reconnect handshake. Clearing a token
    // must also prevent an abandoned handshake from storing it again.
    private val resumeLock = Any()
    private var reconnectToken: String? = null
    private var abandonedClient: RexClient? = null
    private val ready = CompletableDeferred<Unit>()
    private var runner: Job? = null
    @Volatile private var runnerScope: CoroutineScope? = null
    @Volatile private var dialStartedAtNanos: Long = 0L

    /** The pane streams being watched now, so coming back can hurry the ones that are redialing. */
    private val streams: MutableSet<TerminalStream> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * True while the control connection in use has told Rex which session this client is on, which
     * is what a data ticket and every pane call need. A pane that starts before that is refused,
     * and then waits out its backoff while the person looks at an empty pane.
     */
    private val attached = MutableStateFlow(false)

    /**
     * Every keystroke, paste and typed text, in the order it was typed. Rex runs `client.key` and
     * `block.event` in order but `terminal.write` whenever it arrives, so two writes sent without
     * waiting can swap places. One sender drains this queue and waits for each reply, which keeps
     * the order, and nothing else waits on it, so input never queues behind another call.
     */
    private val inputQueue = TerminalInputQueue()

    /** Wakes the wait between connection attempts. */
    private val retry = Channel<Unit>(Channel.CONFLATED)
    private val noticeIds = java.util.concurrent.atomic.AtomicLong()

    /** False while nobody can see the screen; the polls wait instead of reading it. */
    private val active = MutableStateFlow(true)

    /** How many times a connection has gone live; the retry loop sees by it whether an attempt was up. */
    @Volatile private var lives = 0

    /**
     * True while background alerts want each pane's status kept current. The status reader then
     * also runs with the screen off - it reads a pane once, after which Rex's events keep it - and
     * the loops that take and size panes still wait for someone to look.
     */
    private val watching = MutableStateFlow(false)

    fun start(scope: CoroutineScope, preferredSessionId: String? = null): Job {
        preferred = preferredSessionId
        runnerScope = scope
        val job = scope.launch {
            var backoff = MIN_BACKOFF_MS
            // Failed attempts in a row, for the away cap: a host off all night is tried less and less.
            var failures = 0
            while (isActive) {
                val livesBefore = lives
                try {
                    runConnection()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!isActive) break
                    trace("connection ended: " + generateSequence(e as Throwable) { it.cause }.joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message}" })
                    // A connection that was up starts over from the shortest wait.
                    if (lives != livesBefore) {
                        backoff = MIN_BACKOFF_MS
                        failures = 0
                    }
                    val problem = e.toProblem()
                    _state.update {
                        it.copy(
                            phase = if (it.phase == Phase.Live || it.phase == Phase.Reconnecting) Phase.Reconnecting else Phase.Connecting,
                            problem = problem,
                        )
                    }
                    // A wrong key or an unconfirmed host key stays wrong until the person changes it.
                    if (e.isFatalConnectionProblem()) {
                        _state.update { it.copy(phase = Phase.Failed) }
                        break
                    }
                    // This address could not be reached: the next one is tried now, not after a wait.
                    if (routes?.failed(problem) == true) {
                        trace("trying the next address (${routes.routes.indexOf(routes.current) + 1} of ${routes.routes.size})")
                        continue
                    }
                    failures++
                    val jitter = if (dialLimiter == null) 0L
                        else kotlin.random.Random.nextLong(0, maxOf(1L, backoff / 4))
                    val woken = waitToRetry(backoff + jitter, retry)
                    // Away from the screen (background mode) a host that stays down is tried less
                    // often: a network change, or the screen coming back, wakes the wait at once.
                    val cap = if (active.value) MAX_BACKOFF_MS else awayBackoffCap(failures)
                    backoff = if (woken) MIN_BACKOFF_MS else (backoff * 2).coerceAtMost(cap)
                    if (woken) failures = 0
                }
            }
        }
        runner = job
        return job
    }

    suspend fun awaitReady() {
        ready.await()
    }

    /**
     * Pauses the screen and status polls while the app is in the background, and reads the screen
     * at once when it comes back.
     *
     * Android cuts an app's network soon after it leaves the screen unless a foreground service
     * holds it, so the sockets are often dead on return - and a connection that died quietly looks
     * open until OkHttp's ping notices, minutes later. Coming back therefore skips any
     * backoff, and checks a connection that still claims to be live with one quick call, replacing
     * it at once when that goes unanswered. That is the wait a pane used to sit through.
     */
    fun setActive(visible: Boolean) {
        val wasVisible = active.value
        active.value = visible
        if (!visible || wasVisible) return
        // A pane stream that is redialing may be stuck on a dial made while the network was cut.
        streams.forEach { it.retryNow() }
        if (_state.value.phase != Phase.Live) {
            // A dial started while the app was away may be stuck on a dead network; abort it to
            // start fresh. Keep a dial that only just started (such as right after the OS unfroze
            // the process on return), so coming back does not cancel a handshake that is succeeding.
            if (_state.value.phase == Phase.Connecting || _state.value.phase == Phase.Reconnecting) {
                val started = dialStartedAtNanos
                if (started != 0L && System.nanoTime() - started >= FRESH_DIAL_GRACE_NS) {
                    clientRef.get()?.close()
                }
            }
            retry.trySend(Unit)
            return
        }
        checkOrReconnect("after the app came back")
    }

    /**
     * Asks the live control connection one quick question and replaces it when that goes
     * unanswered. An answer that is an error is still an answer.
     */
    private fun checkOrReconnect(why: String) {
        val client = clientRef.get() ?: return
        val scope = runnerScope ?: return
        scope.launch {
            if (!answers(client) && clientRef.get() === client) {
                trace("control connection did not answer $why; reconnecting")
                reconnectNow()
            }
        }
    }

    private suspend fun answers(client: RexClient, timeoutMs: Long = LIVENESS_MS): Boolean {
        val askedAt = System.nanoTime()
        return try {
            client.call("session.list", null, timeoutMs = timeoutMs)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: RexCallException) {
            true
        } catch (e: RexTimeoutException) {
            // Late is not dead: on a relayed tailnet path a pane's snapshot can sit in front of the
            // answer. Anything that came in from the host meanwhile - an event, a pane's bytes -
            // says the path works, and replacing the connection would only start that again.
            val talking = heardSince(client, askedAt)
            if (talking) trace("control connection answered late, but the host was heard meanwhile; kept")
            talking
        } catch (e: Exception) {
            false
        }
    }

    /** Whether anything came in from the host after [since] ([System.nanoTime]): on [client], or on a pane's stream. */
    private fun heardSince(client: RexClient, since: Long): Boolean =
        client.lastHeardNanos - since > 0 || streamHeardNanos - since > 0

    /** When a pane's stream last received anything, as [System.nanoTime]. */
    @Volatile private var streamHeardNanos = System.nanoTime() - Long.MAX_VALUE / 2

    /**
     * The phone's network changed. A connection on it is redialed at once, as its socket died with
     * the network. With [roams] it goes through a tailnet tunnel instead (Tailscale's or Netbird's
     * userspace TCP over WireGuard), which follows the phone onto the new network: a live one is
     * asked first and kept when it answers, so a roam costs no new connection, no re-read of every
     * pane and no new snapshot.
     */
    fun networkChanged(roams: Boolean) {
        if (roams && _state.value.phase == Phase.Live && clientRef.get() != null) {
            checkOrReconnect("after a network change")
        } else {
            reconnectNow()
        }
    }

    /**
     * While the screen is on, asks [client] a quick question every [livenessEveryMs] and replaces
     * the connection when nothing comes back from the host within [livenessTimeoutMs]: not the
     * answer, and not anything else (see [answers]). The WebSocket ping is Rex's 120 s, which is all a
     * phone in a pocket needs; someone looking at the screen should not wait minutes to see a
     * dead connection. An answer that is an error is still an answer.
     */
    private suspend fun livenessLoop(client: RexClient) {
        while (true) {
            active.first { it }
            delay(livenessEveryMs)
            if (!active.value) continue
            if (!answers(client, livenessTimeoutMs) && clientRef.get() === client) {
                trace("control connection did not answer its check; reconnecting")
                reconnectNow()
                return
            }
        }
    }

    fun setWatching(on: Boolean) {
        watching.value = on
    }

    /** Skips the rest of the wait before the next connection attempt. Nothing to skip while live. */
    fun retryNow() {
        if (_state.value.phase != Phase.Live) retry.trySend(Unit)
    }

    /**
     * Drops the connection and makes a new one at once: the network it ran on went away, and a
     * socket on a vanished network can take a minute of pings to notice. Rex resumes it: the drop
     * sends no close frame, which would end the client and close its streams with 1001.
     */
    fun reconnectNow() {
        clientRef.get()?.drop()
        // The pane streams ran on the same network, so they are as dead as the control connection.
        streams.forEach { it.reconnectNow() }
        retry.trySend(Unit)
    }

    fun note(problem: Problem) {
        val notice = Notice(noticeIds.incrementAndGet(), problem)
        _state.update { it.copy(notice = notice) }
    }

    fun dismissNotice(id: Long) {
        _state.update { if (it.notice?.id == id) it.copy(notice = null) else it }
    }

    /**
     * Tears the session down: cancel, then wait for the connection's NonCancellable finally to
     * disown its pane before the socket closes. Suspending, because that wait is a network round
     * trip and callers used to pay for it on the main thread.
     */
    suspend fun stop() {
        val job = runner
        releasedBlocks.clear()
        job?.cancel()
        // A caller may be about to close the transport or replace this host. An elapsed
        // cleanup budget is not proof the old runner has stopped. Abort its control socket
        // to wake pending RPCs, then join the runner before allowing transport disposal.
        if (job != null && withTimeoutOrNull(4_000) { job.join(); true } != true) {
            abandonControl(clientRef.get())
            job.join()
        }
        if (runner === job) runner = null
        clientRef.getAndSet(null)?.close()
        _state.update { it.copy(phase = Phase.Idle, resumed = false) }
    }

    /**
     * Called after the terminal collector stops, without closing the control socket.
     * Unlike Release, navigating away does not mark a pane as explicitly released.
     */
    suspend fun deactivateTerminal() {
        // New UI actions have already been fenced by the coordinator. Do not dispatch queued
        // input from the retired terminal. An RPC already sent cannot be recalled.
        val inputClient = clientRef.get()
        val drained = inputQueue.fence(2_000)
        if (!drained && inputClient != null && clientRef.get() === inputClient) {
            // Abort before waiting for ownership: a key binding may be holding ownership while
            // awaiting the same missing reply.
            abandonControl(inputClient)
            trace("retired terminal: input acknowledgement uncertain; abandoned control client")
        }
        ownership.withLock {
            releaseAllClaims(clientRef.get())
            shownPane = null
            _state.update { st ->
                st.copy(owning = false, released = st.view?.focusedBlock()?.id?.let { it in releasedBlocks } ?: false)
            }
        }
    }

    /** Caller holds ownership. Release explicit and potentially implicit claims, not other clients' claims. */
    private suspend fun releaseAllClaims(client: RexClient?, keepSession: String? = state.value.activeSessionId) {
        if (possibleScriptClaims) {
            // A Lua key binding can have attached or claimed a different session, including
            // one not yet published by the event collector. Enumerate the SERVER's sessions,
            // not the cached view. Detaching is a no-op for sessions we never joined.
            val confirmed = client != null && sweepScriptClaims(client, keepSession)
            if (!confirmed) {
                abandonControl(client)
                trace("retired scripted client: cross-session release unconfirmed; discarded resume token")
            }
            possibleScriptClaims = false
            possibleImplicitClaims.clear()
            clearTrackedClaim()
            return
        }
        releaseTrackedClaim(client)
        val sessions = possibleImplicitClaims.toList()
        for (sid in sessions) {
            val released = if (client == null) false else withTimeoutOrNull(2_500) {
                repeat(2) {
                    try {
                        // No block_ids: Rex releases every claim this client has in this session,
                        // including claims not yet present in the local view.
                        client.call("session.disown_block", JSONObject().put("session_id", sid), timeoutMs = 1_000)
                        return@withTimeoutOrNull true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: RexCallException) {
                        if (e.code == "session_not_found") return@withTimeoutOrNull true
                    } catch (_: Exception) {
                    }
                    delay(100)
                }
                false
            } == true
            if (!released) {
                abandonControl(client)
                trace("retired session $sid: implicit claims unconfirmed; discarded resume token")
                break
            }
        }
        possibleImplicitClaims.clear()
    }

    /**
     * Caller holds ownership, after input/actions are fenced and outstanding calls have settled.
     * Preserve attach_all monitoring and (if it still exists) the selected attachment.
     * The total budget is bounded even for a slow server or a very large session list.
     * A server without detach support, or a malformed/failed response, forces a fresh client.
     */
    private suspend fun sweepScriptClaims(client: RexClient, keepSession: String?): Boolean =
        withTimeoutOrNull(5_000) {
            try {
                val response = client.call("session.list", timeoutMs = 1_500)
                val sessions = response.getJSONArray("sessions")
                if (sessions.length() > 128) return@withTimeoutOrNull false
                val ids = (0 until sessions.length()).map {
                    val id = sessions.getJSONObject(it).get("session_id") as? String
                    require(!id.isNullOrBlank()) { "Invalid session ID in release sweep" }
                    id
                }.distinct()
                // Drop all other individual attachments, without stopping global subscription.
                for (sid in ids) {
                    if (sid == keepSession) continue
                    client.call("session.detach", JSONObject().put("session_id", sid), timeoutMs = 1_200)
                }
                if (keepSession != null && keepSession in ids) {
                    try {
                        client.call("session.disown_block", JSONObject().put("session_id", keepSession),
                            timeoutMs = 1_200)
                    } catch (e: RexCallException) {
                        if (e.code != "session_not_found") throw e
                    }
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                trace("script release sweep failed: ${e.message}")
                false
            }
        } == true

    private fun clearTrackedClaim() {
        ownedBlock = null
        ownedSession = null
        claimConfirmed = false
        sizeSync.invalidate()
    }

    /** Called under ownership. A successful disown is preferable to any control reconnect. */
    private suspend fun releaseTrackedClaim(client: RexClient?) {
        val block = ownedBlock ?: return
        val sid = ownedSession ?: return
        val released = if (client == null) false else withTimeoutOrNull(2_500) {
            repeat(2) {
                try {
                    client.call(
                        "session.disown_block",
                        JSONObject().put("session_id", sid).put("block_ids", JSONArray().put(block)),
                        timeoutMs = 1_000,
                    )
                    return@withTimeoutOrNull true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RexCallException) {
                    // bad_request can also mean the client is not attached. It is NOT confirmation.
                    if (e.code in setOf("not_found", "session_not_found")) return@withTimeoutOrNull true
                    if (e.code == "bad_request") {
                        // Only treat a bad_request as settled if the authoritative view no longer
                        // contains that pane (a close event may not have arrived yet).
                        try {
                            // A detached block is absent from session.view but still exists.
                            val list = client.call("session.list_blocks",
                                JSONObject().put("session_id", sid), timeoutMs = 500).optJSONArray("blocks")
                            if (list != null && (0 until list.length()).all {
                                    list.optJSONObject(it)?.optNullableString("block_id") != null &&
                                        list.optJSONObject(it)?.optNullableString("block_id") != block
                                }) return@withTimeoutOrNull true
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (missing: RexCallException) {
                            if (missing.code in setOf("not_found", "session_not_found")) return@withTimeoutOrNull true
                        } catch (_: Exception) {
                        }
                    }
                } catch (_: Exception) {
                }
                delay(100)
            }
            false
        } == true
        if (!released) {
            // Rex restores ownership on a resumed client. Never resume a client whose release was
            // not confirmed. The server transfers ownership when it detects the lost connection.
            abandonControl(client)
            trace("retired pane $block: disown unconfirmed; discarded resume token")
        }
        clearTrackedClaim()
    }

    private fun abandonControl(expected: RexClient?) {
        val abandoned = synchronized(resumeLock) {
            val current = clientRef.get()
            if (expected != null && current !== expected) return
            reconnectToken = null
            abandonedClient = current
            attached.value = false
            // Publish the loss before an opener waiting for Live can proceed.
            _state.update { if (it.phase == Phase.Live) it.copy(phase = Phase.Reconnecting, owning = false) else it }
            current
        }
        // An abort also handles a handshake still in progress.
        abandoned?.abort()
        retry.trySend(Unit)
    }

    fun setSize(cols: Int, rows: Int, cellWidthPx: Int, cellHeightPx: Int) {
        sizeSync.update(cols, rows, cellWidthPx, cellHeightPx)
    }

    /**
     * Opens a session on [rememberedBlock], the pane the phone showed there last time, when it
     * still exists; otherwise on the pane Rex has focused. With [windowId] it opens on that tab
     * instead, on its remembered or focused pane. The pane is focused before the view is published,
     * so the terminal never shows another pane first, and one focus call moves the tab and the pane.
     *
     * With [trustBootstrap], a session that `session.bootstrap` chose on this connection is not
     * attached again: the bootstrap attached it and sent its view, which events have kept current
     * since. That saves a round trip when the app goes back to the last tab at launch.
     */
    suspend fun openSession(
        sessionId: String,
        rememberedBlock: String? = null,
        windowId: String? = null,
        trustBootstrap: Boolean = false,
    ) {
        val client = liveClient()
        ownership.withLock {
            requireCurrent(client)
            if (ownedSession != sessionId) releaseAllClaims(client)
        }
        structure.withLock {
            requireCurrent(client)
            val bootstrapped = state.value.takeIf {
                trustBootstrap && it.activeSessionId == sessionId && sessionId in attachedSessions && sessionId in it.viewsRefreshed
            }?.views?.get(sessionId)
            val reply = if (bootstrapped == null) mutationCall(client, "session.attach", JSONObject().put("session_id", sessionId)) else null
            requireCurrent(client)
            val fromRex = reply?.let { parseView(it.payload.getJSONObject("view")) }
            if (fromRex != null && fromRex.sessionId != sessionId) throw NotReadyException("Rex returned a different session")
            val previous = state.value.views[sessionId]
            val refreshed = sessionId in _state.value.viewsRefreshed
            // Do not force an older attach view back over a newer accepted view.
            val older = reply?.sequence?.let { seq -> attachSequences[sessionId]?.let { seq < it } } == true
            val view = when {
                fromRex == null -> bootstrapped!!
                refreshed && previous != null && (older || fromRex.revision < previous.revision) -> previous
                else -> fromRex
            }
            if (older && previous == null) throw NotReadyException("Session changed while attaching")
            val pane = view.paneToShow(rememberedBlock ?: places[sessionId], windowId)
            if (pane != null) places[sessionId] = pane.id
            val placed = view.placedAt(places[sessionId])
            val removed = previous?.allBlocks()?.map { it.id }.orEmpty()
            if (reply != null) rememberAttachSequence(sessionId, reply.sequence)
            attachedSessions += sessionId
            if (fromRex != null && view === fromRex) noteRexFocus(fromRex)
            preferred = sessionId
            _state.update {
                it.copy(
                    owning = false, released = false, closed = null, activeSessionId = sessionId, view = placed,
                    views = it.views + (sessionId to placed),
                    viewsRefreshed = it.viewsRefreshed + sessionId,
                    sessions = mergeSession(it.sessions, ListedSession(sessionId, placed.label)),
                )
            }
            forgetRemovedBlocks(removed)
            statusWake.trySend(Unit)
        }
    }

    /** Creates a session with one tab, a shell or [template]'s tab (see [LaunchTemplate]), and shows it. */
    suspend fun createShell(label: String?, template: LaunchTemplate? = null) {
        val window = JSONObject().put(
            "layout",
            JSONObject().put(
                "block",
                template?.block() ?: JSONObject().put("flavor", "com.superlogical.terminal.shell"),
            ),
        )
        template?.tabLabel?.takeIf { it.isNotEmpty() }?.let { window.put("window_label", it) }
        val body = JSONObject().put("initial_windows", JSONArray().put(window))
        if (!label.isNullOrBlank()) body.put("label", label.trim())
        val client = liveClient()
        val id = structure.withLock {
            requireCurrent(client)
            val payload = mutationCall(client, "session.create", body).payload
            requireCurrent(client)
            val created = payload.getString("session_id")
            val createdLabel = label?.trim().takeUnless { it.isNullOrEmpty() } ?: created
            _state.update { it.copy(sessions = mergeSession(it.sessions, ListedSession(created, createdLabel))) }
            created
        }
        openSession(id)
    }

    /**
     * Makes a tab and shows it on the phone; the desktop stays on the tab it has. With [template],
     * the tab starts in its directory running its command, labelled with its name.
     */
    suspend fun newWindow(template: LaunchTemplate? = null) {
        val sid = requireSession()
        val body = JSONObject()
            .put("session_id", sid)
            .put("focus", false)
            .put(
                "layout",
                JSONObject().put(
                    "block",
                    template?.block() ?: JSONObject().put("flavor", "com.superlogical.terminal.shell"),
                ),
            )
        template?.tabLabel?.takeIf { it.isNotEmpty() }?.let { body.put("window_label", it) }
        try {
            val made = rpc("session.new_window", body)
            val block = made.optJSONArray("block_ids")?.optString(0)?.takeIf { it.isNotEmpty() } ?: return
            places[sid] = block
            _state.update { it.copy(closed = null) }
            // The view event that announces the tab may already have come; this one surely has it.
            refreshView(sid)
        } finally {
            if (arriving?.first == sid) arriving = null
        }
    }

    suspend fun split(vertical: Boolean) {
        val sid = requireSession()
        val anchor = _state.value.view?.focusedBlock()?.id
        val body = JSONObject()
            .put("session_id", sid)
            .put("direction", if (vertical) "vertical" else "horizontal")
            .put("side", "after")
            .put("ratio", 0.5)
            .put("focus", false)
            .put(
                "layout",
                JSONObject().put(
                    "block",
                    JSONObject().put("flavor", "com.superlogical.terminal.shell"),
                ),
            )
        if (anchor != null) body.put("anchor_id", anchor)
        try {
            val made = rpc("session.new_split", body)
            // The new pane is shown here; the desktop keeps the focus it has.
            val block = made.optJSONArray("block_ids")?.optString(0)?.takeIf { it.isNotEmpty() } ?: return
            places[sid] = block
            _state.update { it.copy(closed = null) }
            refreshView(sid)
        } finally {
            if (arriving?.first == sid) arriving = null
        }
    }

    /**
     * Shows a pane, and so its tab, on the phone. Rex's focus is the desktop's and is not touched:
     * moving it made the desktop follow the phone onto the same pane, and the two then took that
     * pane from each other, resizing it every time.
     */
    suspend fun focusBlock(blockId: String) {
        shownPane = null
        structure.withLock {
            val sid = requireSession()
            if (_state.value.view?.takeIf { it.sessionId == sid }?.allBlocks()?.none { it.id == blockId } != false) {
                return@withLock
            }
            places[sid] = blockId
            _state.update { it.copy(closed = null) }
            showLocally { it.placedAt(blockId) }
        }
    }

    /**
     * Leaves the note that the shown pane was closed, for the pane the view moved to: the one Rex
     * shows in that session. It becomes the phone's own place there.
     */
    fun leaveClosedPane() {
        shownPane = null
        _state.update { st ->
            val sid = st.closed?.sessionId ?: return@update st
            st.view?.takeIf { it.sessionId == sid }?.focusedBlock()?.id?.let { places[sid] = it }
            st.copy(closed = null)
        }
    }

    /** Shows a tab on the phone, on the pane the phone last showed there or the tab's own focus. */
    suspend fun focusWindow(windowId: String) {
        val sid = requireSession()
        val view = _state.value.view ?: return
        val pane = view.paneToShow(places[sid], windowId) ?: return
        focusBlock(pane.id)
    }

    /** Closes a pane, the shown one by default. Closing a session's last pane destroys the session. */
    suspend fun closeBlock(blockId: String? = null) {
        val sid = requireSession()
        val view = _state.value.view?.takeIf { it.sessionId == sid }
        val block = blockId ?: view?.focusedBlock()?.id ?: return
        val blocks = view?.allBlocks()
        if (blocks != null && blocks.size == 1 && blocks[0].id == block) {
            destroySession()
            return
        }
        closingHere += block
        try {
            rpc("block.close", JSONObject().put("session_id", sid).put("block_id", block))
        } catch (e: Exception) {
            closingHere -= block
            throw e
        }
    }

    /** Closes a tab and every pane in it, the shown tab by default. Closing a session's last tab destroys the session. */
    suspend fun closeWindow(windowId: String? = null, sessionId: String? = null) {
        val sid = sessionId ?: requireSession()
        val view = if (sessionId == null) {
            _state.value.view?.takeIf { it.sessionId == sid }
        } else {
            _state.value.views[sid] ?: _state.value.view?.takeIf { it.sessionId == sid }
        }
        val window = windowId ?: view?.activeWindow()?.id
        if (window == null && sessionId != null) return
        val windows = view?.windows
        if (window != null && windows != null && windows.size == 1 && windows[0].id == window) {
            destroySession(sid)
            return
        }
        val blocks = windows?.firstOrNull { it.id == window }?.blocks.orEmpty().map { it.id }
        closingHere += blocks
        val body = JSONObject().put("session_id", sid)
        if (window != null) body.put("window_id", window)
        try {
            rpc("session.close_window", body)
        } catch (e: Exception) {
            closingHere -= blocks
            throw e
        }
    }

    suspend fun destroySession(sessionId: String? = null) {
        val sid = sessionId ?: requireSession()
        val wasActive = _state.value.activeSessionId == sid
        val client = liveClient()
        structure.withLock {
            requireCurrent(client)
            mutationCall(client, "session.destroy", JSONObject().put("session_id", sid))
            requireCurrent(client)
            dropSession(sid)
        }
        // Its blocks are gone with it; never clear a claim belonging to another session.
        ownership.withLock {
            possibleImplicitClaims -= sid
            if (ownedSession == sid) clearTrackedClaim()
        }
        if (wasActive) {
            val next = _state.value.activeSessionId
            if (next != null) openSession(next)
        }
    }

    suspend fun renameSession(label: String, sessionId: String? = null) {
        val sid = sessionId ?: requireSession()
        rpc("session.set_label", JSONObject().put("session_id", sid).put("label", label))
    }

    /**
     * Moves [sessionId] to place [to] in Rex's session order, the one every client shows
     * (`session.move`), without attaching it. The list here follows Rex's `session_moved`, which
     * every client gets, this one too.
     */
    suspend fun moveSession(sessionId: String, to: Int) {
        val order = _state.value.sessions.map { it.id }
        val place = placement(order, sessionId, to) ?: return
        val body = JSONObject().put("session_id", sessionId)
        if (place.before != null) body.put("before_session_id", place.before)
        rpc("session.move", body)
    }

    /**
     * Moves tab [windowId] of [sessionId] to place [to] in its session's tab order
     * (`session.move_window`), the order of Rex's tab bar; the active tab and the panes stay.
     */
    suspend fun moveWindow(sessionId: String, windowId: String, to: Int) {
        val view = _state.value.views[sessionId] ?: _state.value.view?.takeIf { it.sessionId == sessionId } ?: return
        val place = placement(view.windows.map { it.id }, windowId, to) ?: return
        val body = JSONObject().put("session_id", sessionId).put("window_id", windowId)
        if (place.before != null) body.put("before_window_id", place.before)
        val revision = rpc("session.move_window", body).optLong("revision", -1)
        // The answer can come before session_view_changed; the view is read again unless it came.
        if ((_state.value.views[sessionId]?.revision ?: -1) < revision) refreshView(sessionId)
    }

    suspend fun renameWindow(label: String, windowId: String? = null, sessionId: String? = null) {
        val sid = sessionId ?: requireSession()
        val view = if (sessionId == null) {
            _state.value.view?.takeIf { it.sessionId == sid }
        } else {
            _state.value.views[sid] ?: _state.value.view?.takeIf { it.sessionId == sid }
        }
        val window = windowId ?: view?.activeWindow()?.id ?: return
        rpc(
            "session.set_window_label",
            JSONObject().put("session_id", sid).put("window_id", window).put("label", label),
        )
    }

    suspend fun renameBlock(label: String, blockId: String? = null) {
        val sid = requireSession()
        val block = blockId ?: _state.value.view?.focusedBlock()?.id ?: return
        rpc(
            "session.set_block_label",
            JSONObject().put("session_id", sid).put("block_id", block).put("label", label),
        )
    }

    /** Types [text] into the shown pane, after everything typed before it. */
    suspend fun sendText(text: String) {
        if (text.isEmpty()) return
        enqueueWrite(text).await()
    }

    /**
     * The Rex servers this one knows by label (`hosts.list`), read for an import: the endpoints the
     * phone can use, and the hosts it cannot, as [HostImportParse]. Changes nothing.
     */
    suspend fun hostList(): HostImportParse = RexHostList.read(rpc("hosts.list", JSONObject()))

    /**
     * Keystrokes and mouse reports from the terminal view arrive as UTF-8 bytes. They join the
     * input queue without waiting, so a swipe is never throttled by the caller.
     */
    fun writeBytes(data: ByteArray) {
        if (data.isEmpty()) return
        enqueueWrite(String(data, Charsets.UTF_8))
    }

    /** A view may flush its last bytes after the phone has already selected another pane. */
    fun writeBytesTo(sessionId: String, blockId: String, data: ByteArray) {
        if (data.isNotEmpty()) enqueueWrite(String(data, Charsets.UTF_8), sessionId to blockId)
    }

    /** [writeBytes], with a way to wait until Rex has the bytes; for tests. */
    internal fun writeBytesAwaitable(data: ByteArray): CompletableDeferred<Unit> =
        enqueueWrite(String(data, Charsets.UTF_8))

    /**
     * Sends [file] to a pane with Rex's native upload. [sessionId] and [blockId] fix the target when
     * the file is picked, so moving around the app while it is staged or sent cannot deliver it
     * somewhere else. The flow reports every phase and ends with the final one; cancelling it
     * stops the upload, and a stop after the half-close is reported as [UploadPhase.Uncertain]
     * rather than retried.
     */
    fun upload(
        file: File,
        name: String,
        sessionId: String? = null,
        blockId: String? = null,
    ): Flow<UploadProgress> = channelFlow {
        val sid = sessionId ?: requireSession()
        val block = blockId
            ?: _state.value.view?.focusedBlock()?.id
            ?: throw NotReadyException("No terminal in this window")
        val uploader = FileUpload(
            endpoint,
            httpFactory,
            uploadClientFactory,
            trace,
        )
        uploader.upload(sid, block, file, name) { trySend(it) }
    }.flowOn(Dispatchers.IO)

    suspend fun paste(text: String) {
        if (text.isEmpty()) return
        val (sid, block) = requireBlock()
        pasteInPieces(sid, block, text)
    }

    /**
     * The shown pane's output, screen and scrollback, as plain text with each line as the program
     * wrote it (`format` with `trim` and `unwrap`). Rex hands a large one over in parts
     * (`blob_read`); past [maxBytes] only the newest output is kept, from the start of a line.
     */
    suspend fun paneText(maxBytes: Int = MAX_TEXT_BYTES): PaneText {
        val (sid, block) = requireBlock()
        suspend fun call(method: String, args: JSONObject) = rpc(
            "com.superlogical.terminal.$method",
            JSONObject().put("session_id", sid).put("block_id", block).put("args", args),
        )
        val first = call(
            "format",
            JSONObject().put("format", "text").put("trim", true).put("unwrap", true).put("max_bytes", TEXT_PART_BYTES),
        )
        val head = first.optString("content").toByteArray()
        val id = first.optLong("id")
        if (id <= 0) return PaneText(String(head, Charsets.UTF_8), cut = false)
        val total = first.optLong("total", -1)
        val cut = total > maxBytes
        val text = ByteArrayOutputStream()
        var offset: Long
        if (cut) {
            // One byte early, to tell whether the newest output starts on a line.
            offset = total - maxBytes - 1
        } else {
            text.write(head)
            offset = head.size.toLong()
        }
        while (true) {
            val part = call("blob_read", JSONObject().put("id", id).put("offset", offset).put("max_bytes", TEXT_PART_BYTES))
            val data = part.optString("data").toByteArray()
            text.write(data)
            offset += data.size
            if (part.optBoolean("eof", true) || data.isEmpty()) break
        }
        var bytes = text.toByteArray()
        // Read from the middle, the first line may start part-way, even part-way through a character.
        // A newline in the extra byte before the cut means the cut is on a line: that line is whole.
        // When the newest output is one line longer than the limit, its end is kept instead, from
        // the first whole character, so the pane never reads as empty.
        if (cut) {
            var start = bytes.indexOf('\n'.code.toByte()) + 1
            if (start == 0 || start == bytes.size) {
                start = 1
                while (start < bytes.size && bytes[start].toInt() and 0xC0 == 0x80) start++
            }
            bytes = bytes.copyOfRange(start, bytes.size)
        }
        val out = String(bytes, Charsets.UTF_8)
        return PaneText(out, cut)
    }

    /**
     * Rex's Clear Terminal (`com.superlogical.terminal.clear`): the screen and scrollback go, the
     * line being typed stays at the top. Nothing changes under a full-screen program.
     */
    suspend fun clearPane() = paneMethod("clear")

    /** Rex's Reset Terminal (`…reset`): the terminal starts over, cleared; the program keeps running. */
    suspend fun resetPane() = paneMethod("reset")

    private suspend fun paneMethod(method: String) {
        val (sid, block) = requireBlock()
        rpc("block.method", JSONObject().put("session_id", sid).put("block_id", block).put("method", method))
    }

    /**
     * A folder of the host, as the shown pane's program would resolve [path]
     * (`com.superlogical.terminal.list_dir`): empty is the program's working directory, `~` its
     * home. Files are listed too, marked.
     */
    suspend fun listDir(path: String, files: Boolean = true, limit: Int = LIST_DIR_LIMIT): DirListing {
        val (sid, block) = requireBlock()
        val args = JSONObject().put("path", path).put("files", files).put("limit", limit)
        val reply = rpc(
            "block.method",
            JSONObject().put("session_id", sid).put("block_id", block).put("method", "list_dir").put("args", args),
        )
        return DirListing.parse(reply)
    }

    suspend fun sendKey(
        code: String,
        mods: String = "",
        text: String = "",
        codepoint: Int = text.firstCodePoint(),
        consumedMods: String = "",
    ) {
        val (sid, block) = requireBlock()
        enqueueInput("client.key", keyPayload(sid, block, code, mods, text, codepoint, consumedMods)).await()
    }

    /**
     * Answers the program in [blockId] of [sessionId] - shown or not - from a notification: [text]
     * pasted, as the key bar's Paste does, so the terminal brackets it when the program asked for
     * that, then Enter. False when the pane could not be reached.
     */
    suspend fun replyTo(sessionId: String, blockId: String, text: String, enter: Boolean = true): Boolean =
        sendToPane("reply") {
            if (text.isNotEmpty()) pasteInPieces(sessionId, blockId, text)
            if (enter) enqueueInput("client.key", keyPayload(sessionId, blockId, "enter", "", "", 0, "")).await()
        }

    /**
     * Approve or Deny for the approval prompt in [blockId] of [sessionId], shown or not: the pane's
     * records are read again from Rex first, and the agent's keys ([approvalKeys]) go only when its
     * prompt is still the one [stamp] names ([promptStamp]), the one the person saw. Anything else,
     * a new question, a record gone or a program that stopped asking, is [PromptAnswer.Changed] and
     * nothing is typed. [PromptAnswer.NotSent] when the pane could not be reached.
     */
    suspend fun answerPrompt(sessionId: String, blockId: String, stamp: String, approve: Boolean): PromptAnswer {
        var answer = PromptAnswer.NotSent
        sendToPane("answer") {
            val args = JSONObject().put("session_id", sessionId).put("block_id", blockId).put("args", JSONObject())
            val now = summarizeStatus(parseProgramRecords(rpc("com.superlogical.terminal.program_status", args)))
            val keys = now?.takeIf { promptStamp(it) == stamp }?.let { approvalKeys(it) }?.keys(approve)
            if (keys == null) {
                answer = PromptAnswer.Changed
                return@sendToPane
            }
            for (key in keys) {
                enqueueInput("client.key", keyPayload(sessionId, blockId, key.code, "", key.text, key.codepoint, "")).await()
            }
            answer = PromptAnswer.Sent
        }
        return answer
    }

    /** Ctrl+C to the program in [blockId] of [sessionId]: a notification's Interrupt. False when the pane could not be reached. */
    suspend fun interrupt(sessionId: String, blockId: String): Boolean =
        sendToPane("interrupt") {
            enqueueInput("client.key", keyPayload(sessionId, blockId, "key_c", "ctrl", "c", 'c'.code, "")).await()
        }

    /** Runs [send] for a notification's action: false, not an error, when the connection or the pane is not there. */
    private suspend fun sendToPane(what: String, send: suspend () -> Unit): Boolean = try {
        send()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        trace("notification $what failed: ${e.message}")
        false
    }

    /**
     * [text] as paste events whose requests each fit the connection's message limit, sent in order.
     * Rex ends the whole connection on a larger one (1009), so a big paste took every pane down
     * with it and was lost; in pieces, the program gets all of it.
     */
    private suspend fun pasteInPieces(sid: String, block: String, text: String) {
        requestPieces(text, messageLimit()).map { enqueueInput("block.event", pastePayload(sid, block, it)) }
            .forEach { it.await() }
    }

    /** The largest message the connection in use takes, as its welcome said; Rex's floor without one. */
    private fun messageLimit(): Int =
        (clientRef.get()?.welcome?.maxMessageBytes ?: MIN_MESSAGE_BYTES).coerceAtLeast(MIN_MESSAGE_BYTES)

    private fun pastePayload(sid: String, block: String, text: String) = JSONObject()
        .put("session_id", sid)
        .put("block_id", block)
        .put("event", JSONObject().put("type", "paste").put("payload", JSONObject().put("text", text)))

    private fun keyPayload(sid: String, block: String, code: String, mods: String, text: String, codepoint: Int, consumedMods: String) = JSONObject()
        .put("session_id", sid)
        .put("block_id", block)
        .put(
            "key",
            JSONObject()
                .put("key", code)
                .put("mods", mods)
                .put("consumed_mods", consumedMods)
                .put("text", text)
                .put("unshifted_codepoint", codepoint)
                .put("composing", false)
                .put("action", "press"),
        )

    private fun enqueueWrite(text: String, target: Pair<String, String> = requireBlock()): CompletableDeferred<Unit> {
        val (sid, block) = target
        return enqueueInput(
            TERMINAL_WRITE,
            JSONObject().put("session_id", sid).put("block_id", block).put("args", JSONObject().put("data", text)),
        )
    }

    /** Queues an input RPC behind everything typed before it; the result completes once Rex has it. */
    private fun enqueueInput(method: String, payload: JSONObject): CompletableDeferred<Unit> {
        val client = clientRef.get() ?: throw NotReadyException("Not connected yet")
        if (!attached.value || state.value.phase != Phase.Live) throw NotReadyException("Not connected yet")
        return inputQueue.enqueue(client, method, payload)
    }

    private suspend fun inputLoop(client: RexClient) {
        inputQueue.run(
            client = client,
            isLive = { clientRef.get() === it && attached.value },
            onScriptKey = { activeClient, method, payload, isCurrent ->
                // Configured Lua may mutate attachments/claims in ANY session; the
                // reply's handled flag is not proof that no such mutation happened.
                ownership.withLock {
                    if (!isCurrent()) throw NotReadyException("Terminal input was cancelled by navigation")
                    possibleScriptClaims = true
                    mutationCall(activeClient, method, payload)
                }
            },
        )
    }

    private suspend fun runConnection() {
        routes?.let { prepare(it.current) }
        val client = clientFactory()
        val token = synchronized(resumeLock) {
            abandonedClient = null
            clientRef.set(client)
            reconnectToken
        }
        // The last failure stays on screen while the next attempt runs: a picker that only says
        // "connecting" while a tunnel is down gives no way to tell retrying from hanging.
        // Keep Reconnecting across retry iterations instead of bouncing back to Connecting.
        _state.update {
            val nextPhase = if (it.phase == Phase.Reconnecting) Phase.Reconnecting else Phase.Connecting
            it.copy(phase = nextPhase, endpointLabel = endpoint.label())
        }
        dialStartedAtNanos = System.nanoTime()
        try {
            val welcome = if (dialLimiter == null) client.connect(endpoint, token)
                else dialLimiter.withPermit { client.connect(endpoint, token) }
            synchronized(resumeLock) {
                if (abandonedClient === client) throw ConnectionDroppedException("Client retired during handshake", null)
                reconnectToken = welcome.reconnectToken
            }
            // The previous runner has stopped, but an old UI request may still be unwinding.
            // Reset structural ordering under the same lock used to commit snapshots.
            structure.withLock {
                attachSequences.clear()
                _state.update { it.copy(viewsRefreshed = emptySet()) }
                listSequence = null
            }
            // Events sent while the connection was down may have been missed, so every pane is
            // read again. Keep the previous snapshot on screen until bootstrap and the status
            // refresh replace it atomically, so a brief reconnect never blanks the UI.
            synchronized(statusLock) {
                statusRead.clear()
                reportedDuringRead.clear()
                attachedSessions.clear()
                heardStatusFrom.clear()
                // A new control connection is a new client to Rex: the old owners name the old one.
                paneOwners.reset()
                clearAllPrompts()
                pendingActionFocus.clear()
                keymapHash = null
                keymapInstanceId = null
                _state.update {
                    it.copy(
                        clientId = welcome.clientId,
                        resumed = welcome.resumed,
                        statusKnown = emptySet(),
                        owning = false,
                        pendingPrompts = emptyList(),
                    )
                }
            }
            coroutineScope {
                val connScope = this
                val bootstrapped = CompletableDeferred<Long?>()
                // A file transfer or an Android launch must not hold up Rex's other events, so
                // the desk's requests wait in line for a worker of their own.
                val opens = clientOpen?.let { opener ->
                    Channel<JSONObject>(Channel.UNLIMITED).also { requests ->
                        launch {
                            for (request in requests) {
                                try {
                                    opener.handle(client, request)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: RexCallException) {
                                    // client.perform may expire while a terminal file is arriving.
                                    // A late reply no longer has a call to answer, not a failed open.
                                    if (e.code == "not_found") trace("client open reply expired")
                                    else note(e.toProblem())
                                } catch (e: Exception) {
                                    note(e.toProblem())
                                }
                            }
                        }
                    }
                }
                launch(start = CoroutineStart.UNDISPATCHED) {
                    client.events.collect { event ->
                        // A request to perform is not a change of the sessions: no bootstrap
                        // snapshot covers it, and it does not wait for one.
                        if (opens != null && event.payload.optString("type") == "client_perform_requested") {
                            opens.trySend(event.payload).getOrThrow()
                            return@collect
                        }
                        val snapshotSequence = bootstrapped.await()
                        val eventSequence = event.sequence
                        // The server may deliver events before the bootstrap response. Its snapshot
                        // already includes events at or below the response sequence, except a pane's
                        // progress bar, which the snapshot does not hold and Rex cannot read back.
                        if (snapshotSequence != null && eventSequence != null &&
                            eventSequence <= snapshotSequence && !event.payload.isProgressEvent()) return@collect
                        try {
                            structure.withLock {
                                requireCurrent(client)
                                onEvent(client, connScope, event.payload, event.sequence)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // A failed structural update cannot leave the monitor live with an
                            // indefinitely stale view. Reconnect and obtain a fresh snapshot.
                            throw ConnectionDroppedException("Event reconciliation failed: ${e.message}", e)
                        }
                    }
                }
                val snapshotSequence = try {
                    structure.withLock { bootstrap(client) }
                } catch (e: Exception) {
                    // The server may have partially established attachments before failing.
                    // The bootstrap contract requires a fresh client, not a resumed one.
                    abandonControl(client)
                    throw e
                }
                synchronized(resumeLock) {
                    if (abandonedClient === client) throw ConnectionDroppedException("Client retired during bootstrap", null)
                    attached.value = true
                    _state.update { st ->
                        val nextNotice = st.notice?.takeUnless {
                            it.problem.trouble == Trouble.Dropped || it.problem.trouble == Trouble.NotReady
                        }
                        st.copy(phase = Phase.Live, problem = null, notice = nextNotice)
                    }
                    lives++
                }
                routes?.live()
                bootstrapped.complete(snapshotSequence)
                if (!ready.isCompleted) ready.complete(Unit)
                streams.forEach { it.retryNow() }
                // Framing a long transcript includes JSON escaping and UTF-8 sizing.
                launch(Dispatchers.Default) { inputLoop(client) }
                launch { loadSessionViews(_state.value.sessions.map { it.id }, skip = _state.value.activeSessionId) }
                launch { refreshKeymap(client, force = true) }
                launch { statusLoop() }
                launch { livenessLoop(client) }
                val cause = client.awaitClosed()
                throw ConnectionDroppedException(cause?.message ?: "Control connection dropped", cause)
            }
        } finally {
            attached.value = false
            clearAllPrompts()
            _state.update {
                val nextPhase = if (it.phase == Phase.Live) Phase.Reconnecting else it.phase
                it.copy(phase = nextPhase, owning = false, pendingPrompts = emptyList())
            }
            withContext(NonCancellable) {
                try {
                    ownership.withLock {
                        // Nothing can be sent on a connection that is over, so no release is left
                        // unconfirmed: Rex keeps the client for a resume and hands its panes back
                        // with it. A script's claims are the exception, as they are anywhere.
                        if (client.ended && !possibleScriptClaims) {
                            possibleImplicitClaims.clear()
                            clearTrackedClaim()
                        } else {
                            releaseAllClaims(client, keepSession = null)
                        }
                    }
                } catch (_: Exception) {
                    abandonControl(client)
                }
            }
            client.close()
            synchronized(resumeLock) {
                if (clientRef.get() === client) clientRef.set(null)
            }
            // Input typed for this connection is not replayed on the next one: the pane may be gone.
            inputQueue.failPending(ConnectionDroppedException("Connection dropped before the input was sent", null))
            sizeSync.invalidate()
        }
    }

    private suspend fun bootstrap(client: RexClient): Long? {
        // 'all' adds block events - a program's status, the shell's directory - which the screen
        // would otherwise have to poll for, one round trip each.
        val body = JSONObject().put("event_scope", "all")
        val preferredId = preferred
        if (!preferredId.isNullOrBlank()) body.put("preferred_session_id", preferredId)
        val reply = client.callWithSequence("session.bootstrap", body)
        val payload = reply.payload
        val sessions = parseSessions(payload.optJSONObject("attach_all")?.optJSONArray("sessions"))
        val selected = payload.optJSONObject("selected_session")
        val fromRex = selected?.optJSONObject("view")?.let { parseView(it) }
        val view = fromRex?.placedAt(places[fromRex.sessionId])
        val active = view?.sessionId ?: selected?.optJSONObject("session")?.optNullableString("session_id")
        active?.let { attachedSessions += it }
        fromRex?.let(::noteRexFocus)
        val sessionIds = sessions.map { it.id }.toSet()
        val oldBlocks = _state.value.views.values.flatMap { it.allBlocks() }.map { it.id }
        // The first snapshot of a connection is what the events that follow it describe.
        view?.let { paneOwners.seed(it.allBlocks().associate { block -> block.id to block.owner }) }
        _state.update {
            val keptViews = it.views.filterKeys { id -> id in sessionIds }
            val nextViews = if (view != null && view.sessionId.isNotEmpty()) keptViews + (view.sessionId to view) else keptViews
            it.copy(
                sessions = sessions,
                activeSessionId = active,
                view = view,
                // A pane that closed while the connection was down is as closed as any other.
                closed = view?.let { v -> closedBy(it, v) } ?: it.closed,
                views = nextViews,
                viewsRefreshed = setOfNotNull(view?.sessionId?.takeIf { id -> id in sessionIds }),
            )
        }
        forgetRemovedBlocks(oldBlocks)
        preferred = active
        listSequence = reply.sequence
        if (view != null) rememberAttachSequence(view.sessionId, reply.sequence)
        return reply.sequence
    }

    /**
     * Fetches the views of [ids], so the home can name their tabs before they are opened.
     * Runs after the connection becomes live; different hosts load independently.
     * session.view neither attaches nor moves the desktop's focus.
     */
    private suspend fun loadSessionViews(ids: List<String>, skip: String? = null) {
        // The structure lock serializes snapshots within a host. Do not queue every view in
        // front of a user opening a pane. Different hosts still load concurrently.
        for (id in ids) {
            if (id == skip) continue
            try {
                refreshView(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                trace("view $id unavailable: ${e.message}")
            }
        }
    }

    /** Caller holds structure; all structural events are consumed in wire order. */
    private suspend fun onEvent(client: RexClient, connScope: CoroutineScope, event: JSONObject, seq: Long?) {
        when (event.optString("type")) {
            "session_created" -> {
                val session = event.optJSONObject("payload")?.optJSONObject("session") ?: return
                val id = session.optNullableString("session_id") ?: return
                if (covered(id, seq, membership = true)) return
                val label = session.optNullableString("label") ?: shortId(id)
                _state.update { it.copy(sessions = mergeSession(it.sessions, ListedSession(id, label))) }
                refreshViewLocked(client, id)
            }
            "session_destroyed" -> {
                val id = event.optJSONObject("payload")?.optNullableString("session_id")
                    ?: event.optNullableString("session_id")
                    ?: return
                if (!covered(id, seq, membership = true)) {
                    dropSession(id)
                }
            }
            // Applied as it says when both sessions are known here; otherwise the list is read again.
            "session_moved" -> {
                if (seq == null || listSequence?.let { seq > it } != false) {
                    val payload = event.optJSONObject("payload") ?: JSONObject()
                    val id = payload.optNullableString("session_id")
                    val before = payload.optNullableString("before_session_id")
                    val known = _state.value.sessions.map { it.id }
                    if (id != null && id in known && (before == null || before in known)) {
                        _state.update { st -> st.copy(sessions = st.sessions.movedBefore(id, before) { it.id }) }
                    } else {
                        refreshSessionListLocked(client)
                    }
                }
            }
            "keymap_changed" -> {
                val hash = event.optJSONObject("payload")?.optNullableString("hash")
                if (hash == null || hash != keymapHash) {
                    connScope.launch { refreshKeymap(client) }
                }
            }
            "event_dropped" -> {
                val droppedType = event.optJSONObject("payload")?.optNullableString("event_type")
                if (droppedType == "keymap_changed") {
                    connScope.launch { refreshKeymap(client, force = true) }
                }
            }
            "client_prompt_requested" -> {
                val payload = event.optJSONObject("payload") ?: return
                onPromptRequested(client, connScope, payload)
            }
            "client_prompt_ended" -> {
                val callId = event.optJSONObject("payload")?.optNullableString("call_id") ?: return
                removePrompt(callId)
            }
            "session_event" -> {
                val payload = event.optJSONObject("payload") ?: return
                val sid = payload.optNullableString("session_id") ?: return
                val inner = payload.optJSONObject("event") ?: return
                onSessionEvent(client, sid, inner, seq)
            }
        }
    }

    /**
     * Runs a server-provided action (Lua `rex.action` from `init.lua` or a titled block action)
     * from the command palette. Interactive actions may wait on `rex.ui` prompts for several
     * minutes, so this uses a generous RPC timeout.
     */
    suspend fun runServerAction(action: ServerAction, args: Map<String, String> = emptyMap()) {
        val client = liveClient()
        val st = _state.value
        val sid = st.activeSessionId
        val blockId = sid?.let { id -> st.view?.takeIf { it.sessionId == id }?.focusedBlock()?.id }
        val payload = JSONObject()
            .put("action", action.name)
            .put("origin", "palette")
        if (sid != null) payload.put("session_id", sid)
        if (sid != null && blockId != null) payload.put("block_id", blockId)
        if (action.kind != ServerActionKind.Block && args.isNotEmpty()) {
            val argsJson = JSONObject()
            for ((k, v) in args) argsJson.put(k, v)
            payload.put("args", argsJson)
        }
        if (action.kind == ServerActionKind.Lua) {
            ownership.withLock { possibleScriptClaims = true }
        }
        val focusToken = sid?.let { id ->
            val existing = st.views[id]?.allBlocks()?.mapTo(HashSet()) { it.id }.orEmpty()
            PendingActionFocus(existing).also { pendingActionFocus[id] = it }
        }
        var succeeded = false
        try {
            client.call("client.action", payload, timeoutMs = SERVER_ACTION_TIMEOUT_MS)
            succeeded = true
        } finally {
            if (sid != null && focusToken != null) {
                if (succeeded) {
                    pendingActionFocus.replace(
                        sid,
                        focusToken,
                        PendingActionFocus(focusToken.existingBlocks, System.nanoTime() + ACTION_FOCUS_WINDOW_NS),
                    )
                } else {
                    pendingActionFocus.remove(sid, focusToken)
                }
            }
            if (action.kind == ServerActionKind.Lua && clientRef.get() === client) {
                withContext(NonCancellable) {
                    ownership.withLock { possibleScriptClaims = true }
                }
            }
        }
        requireCurrent(client)
    }

    /**
     * Answers an open `client_prompt_requested` prompt with `client.reply`. A `not_found` reply
     * is ignored because another connected Rex app or a timeout may have closed the prompt first.
     */
    suspend fun replyPrompt(callId: String, reply: PromptReply) {
        removePrompt(callId)
        val client = liveClient()
        // Resuming a paused Lua action may create new claims after a mid-prompt sweep.
        ownership.withLock { possibleScriptClaims = true }
        val payload = JSONObject()
            .put("call_id", callId)
            .put("result", reply.toJson())
        try {
            client.call("client.reply", payload)
        } catch (e: RexCallException) {
            if (e.code != "not_found") throw e
        }
    }

    private suspend fun refreshKeymap(client: RexClient, force: Boolean = false) {
        if ((client.welcome?.apiRevision ?: 0) < SERVER_ACTIONS_API_REVISION) return
        keymapMutex.withLock {
            if (clientRef.get() !== client || !attached.value) return
            val response = try {
                val request = JSONObject().put("server_actions", "all")
                // Rex keeps the last `actions` it was given, so the phone's own ones go with every
                // call, on each new connection too. Only a revision that performs them is offered.
                if (clientOpen != null && (client.welcome?.apiRevision ?: 0) >= ClientOpen.API_REVISION) {
                    request.put("actions", clientOpen.actions())
                }
                client.call("client.keymap", request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Older Rex servers do not expose `client.keymap`; keep the connection live without it.
                trace("client.keymap unavailable: ${e.message}")
                return
            }
            if (clientRef.get() !== client) return
            val snapshot = parseKeymapSnapshot(response)
            if (!force && snapshot.hash.isNotEmpty() &&
                snapshot.hash == keymapHash && snapshot.instanceId == keymapInstanceId) {
                return
            }
            keymapHash = snapshot.hash.takeIf { it.isNotEmpty() }
            keymapInstanceId = snapshot.instanceId.takeIf { it.isNotEmpty() }
            _state.update { it.copy(serverActions = snapshot.actions) }
        }
    }

    private fun onPromptRequested(client: RexClient, connScope: CoroutineScope, payload: JSONObject) {
        when (val parsed = parseServerPrompt(payload)) {
            is ParsedPrompt.Supported -> {
                val prompt = parsed.prompt
                _state.update { st ->
                    if (st.pendingPrompts.any { it.callId == prompt.callId }) st
                    else st.copy(pendingPrompts = st.pendingPrompts + prompt)
                }
                promptJobs.remove(prompt.callId)?.cancel()
                promptJobs[prompt.callId] = connScope.launch {
                    delay(prompt.timeoutMs)
                    removePrompt(prompt.callId)
                }
            }
            is ParsedPrompt.Unsupported -> {
                connScope.launch {
                    try {
                        client.call(
                            "client.reply",
                            JSONObject()
                                .put("call_id", parsed.callId)
                                .put(
                                    "error",
                                    JSONObject()
                                        .put("code", "not_supported")
                                        .put("message", "Unsupported prompt kind: ${parsed.kind}"),
                                ),
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        trace("client.reply not_supported failed: ${e.message}")
                    }
                }
            }
            ParsedPrompt.Invalid -> Unit
        }
    }

    private fun removePrompt(callId: String) {
        promptJobs.remove(callId)?.cancel()
        _state.update { st ->
            if (st.pendingPrompts.none { it.callId == callId }) st
            else st.copy(pendingPrompts = st.pendingPrompts.filterNot { it.callId == callId })
        }
    }

    private fun clearAllPrompts() {
        promptJobs.drain { it.cancel() }
    }

    private suspend fun onSessionEvent(client: RexClient, sid: String, event: JSONObject, seq: Long?) {
        val payload = event.optJSONObject("payload") ?: JSONObject()
        val type = event.optString("type")
        // A layout snapshot does not contain program status, directory or title. Those events
        // must not be suppressed by the layout watermark.
        if (type == "block_event") {
            if (state.value.sessions.any { it.id == sid }) onBlockEvent(sid, payload)
            return
        }
        if (covered(sid, seq, membership = type == "session_destroyed" || type == "session_label_changed")) return
        when (type) {
            "session_view_changed" -> {
                val revision = payload.optLong("revision")
                val known = if (sid in _state.value.viewsRefreshed) _state.value.views[sid]?.revision ?: -1 else -1
                if (revision > known) refreshViewLocked(client, sid)
            }
            // A queued label event can precede a view we already hold. Ask for the current
            // view instead of overwriting its label with that event's older payload.
            "session_label_changed" -> refreshViewLocked(client, sid)
            "session_destroyed" -> dropSession(sid)
            "block_closed" -> {
                val closed = payload.optNullableString("block_id") ?: event.optNullableString("block_id")
                if (closed != null) {
                    ownership.withLock {
                        if (ownedBlock == closed && ownedSession == sid) clearTrackedClaim()
                    }
                    releasedBlocks -= closed
                    paneOwners.forget(closed)
                }
                refreshViewLocked(client, sid)
            }
            "block_owner_changed" -> onBlockOwnerChanged(sid, payload)
            // Which client owns a pane decides its size, so a change in the layout redraws it.
            "window_closed", "window_created", "active_window_changed" ->
                refreshViewLocked(client, sid)
        }
    }

    /** Whether this control event puts a pane's progress bar up or takes it down. */
    private fun JSONObject.isProgressEvent(): Boolean {
        if (optString("type") != "session_event") return false
        val inner = optJSONObject("payload")?.optJSONObject("event") ?: return false
        if (inner.optString("type") != "block_event") return false
        val name = inner.optJSONObject("payload")?.optString("name")
        return name == "progress_report" || name == "child_exited"
    }

    /** Sessions whose view is being read because one of their panes reported before it was known. */
    private val viewsAsked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * A pane of [sid] reported a status while the phone has no view of that session - its first
     * read failed, or has not come back yet - so its tab could not be on the home, in Running or
     * anywhere: the view is read now, once at a time.
     */
    private fun viewFor(sid: String) {
        if (_state.value.views.containsKey(sid) || _state.value.sessions.none { it.id == sid }) return
        if (!viewsAsked.add(sid)) return
        runnerScope?.launch {
            try {
                refreshView(sid)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The next sweep or event asks again.
            } finally {
                viewsAsked -= sid
            }
        }
    }

    /** A pane's own news: a program's status, or the directory its shell moved to. */
    private fun onBlockEvent(sid: String, event: JSONObject) {
        val block = event.optNullableString("block_id") ?: return
        // Rex sends a bell with an empty payload; an event with none at all is the same bell.
        if (event.optString("name") == "bell") {
            _signals.tryEmit(PaneSignal.Bell(sid, block))
            return
        }
        val body = event.optJSONObject("payload") ?: return
        val name = event.optString("name")
        when (name) {
            "progress_report" -> return setProgress(block, parseProgressReport(body))
            // A program that ended has no work left to show, and its pane may be about to close.
            "child_exited" -> {
                setProgress(block, null)
                onChildExited(block, body)
                return
            }
            "desktop_notification" -> {
                // OSC 9;4 is a progress bar, which shares OSC 9's number: never a notification.
                if (body.optString("title").isEmpty() && OSC_PROGRESS.matches(body.optString("body"))) return
                _signals.tryEmit(PaneSignal.Note(sid, block, body.optString("title"), body.optString("body")))
                return
            }
        }
        synchronized(statusLock) {
            val reported = reportedDuringRead[block]
            var publish = true
            when (name) {
                "program_status_changed" -> {
                    heardStatusFrom += sid
                    changeStatus(block) { applyStatusEvent(it, body) }
                    reported?.programRecordIds?.add(body.optNullableString("id") ?: "")
                    viewFor(sid)
                }
                // Rex drops records on its own - working and blocked ones when the program exits or the
                // shell prompts again - and says so with this event, not with a changed record.
                "program_status_removed" -> {
                    heardStatusFrom += sid
                    val removed = removedStatusIds(body) ?: statusRecords[block].orEmpty().keys
                    changeStatus(block) { removeStatusRecords(it, body) }
                    reported?.programRecordIds?.addAll(removed)
                }
                "pwd_changed" -> {
                    val pwd = reportedPwd(body)
                    if (pwd == null) pwds -= block else pwds[block] = pwd
                }
                "process_changed" -> {
                    val program = foregroundProgram(body)
                    if (program == null) foregrounds -= block else foregrounds[block] = program
                    processCwd(body)?.let {
                        processCwds[block] = it
                        reported?.processCwdChanged = true
                    }
                }
                "title_changed" -> {
                    val title = programTitle(body)
                    val was = titleOf[block]
                    if (title == null) titleOf -= block else titleOf[block] = title
                    // An agent's spinner turns several times a second while it works: a new frame
                    // changes nothing that is shown but the frame, so it is kept for the next state
                    // published, not published on its own.
                    publish = !sameTitleButSpinner(was, title)
                }
                else -> return
            }
            reported?.events?.add(name)
            if (publish) publishStatus()
        }
    }

    /**
     * Puts [block]'s progress bar up, changes it, or takes it down ([progress] null). A bar that
     * hears nothing for [progressStaleMs] goes, as Ghostty's does: Rex keeps no bar to read back,
     * and a program that died mid-way would otherwise leave its bar for good.
     */
    private fun setProgress(block: String, progress: PaneProgress?) {
        synchronized(statusLock) {
            if (progress == null) {
                if (progressOf.remove(block) == null) return
            } else {
                val count = ++progressReports
                progressOf[block] = progress to count
                runnerScope?.launch {
                    delay(progressStaleMs)
                    synchronized(statusLock) {
                        if (progressOf[block]?.second == count) {
                            progressOf -= block
                            publishStatus()
                        }
                    }
                }
            }
            publishStatus()
        }
    }

    private fun reportedPwd(body: JSONObject): String? {
        val pwd = body.optNullableString("pwd")?.takeIf { it.isNotBlank() } ?: return null
        if (!pwd.startsWith("file:", ignoreCase = true)) return pwd
        return try {
            URI(pwd).path?.takeIf { it.isNotEmpty() }
        } catch (_: URISyntaxException) {
            null
        }
    }

    private fun processCwd(body: JSONObject): String? =
        body.optJSONObject("foreground")?.optNullableString("cwd")?.takeIf { it.isNotBlank() }

    private fun publishStatus() {
        synchronized(statusLock) {
            _state.update { st ->
                val visible = st.views.values.flatMap { it.allBlocks() }.map { it.id }.toSet()
                // What Rex holds, plus a working record where only the program's title says it works.
                val held = LinkedHashMap<String, Map<String, ProgramRecord>>()
                for (block in statusRecords.keys + titleOf.keys) if (block in visible) {
                    val records = statusRecords[block].orEmpty()
                    val app = summarizeStatus(records.values.toList())?.app ?: foregrounds[block]
                    held[block] = withTitleWork(records, titleOf[block], app)
                }
                val summary = LinkedHashMap<String, ProgramRecord>()
                for ((block, records) in held) summarizeStatus(records.values.toList())?.let { summary[block] = it }
                // A program that reported itself names the pane; otherwise the foreground process does.
                val programs = LinkedHashMap<String, String>()
                for (block in statusRecords.keys + foregrounds.keys) {
                    paneProgram(summary[block], foregrounds[block])?.let { programs[block] = it }
                }
                val busy = held.filterValues { records -> records.values.any { it.state == "working" || it.state == "blocked" } }.keys.toSet()
                // Rex's order: the root record first, each parent before its children (ids sort that way).
                val all = LinkedHashMap<String, List<ProgramRecord>>()
                for ((block, records) in held) if (records.isNotEmpty()) all[block] = records.values.sortedBy { it.id }
                val directories = processCwds.mapValuesTo(LinkedHashMap()) { (block, path) ->
                    WorkingDirectory(path, processHomes[block])
                }
                // The shell can report a remote path. Reuse the local home only for a matching cwd.
                for ((block, path) in pwds) {
                    val native = directories[block]
                    val home = native?.home?.takeIf { native.path.trimEnd('/') == path.trimEnd('/') }
                    directories[block] = WorkingDirectory(path, home)
                }
                // Each map that came out the same is the one already published, so whoever shows it
                // (every row on the home) sees the same instance and need not be composed again.
                st.copy(
                    blockStatus = kept(st.blockStatus, summary),
                    records = kept(st.records, all),
                    busy = kept(st.busy, busy),
                    statusSince = kept(st.statusSince, sinceOf.filterKeys { it in visible }),
                    directories = directories.filterKeys { it in visible },
                    programs = kept(st.programs, programs.filterKeys { it in visible }),
                    titles = kept(st.titles, titleOf.filterKeys { it in visible }),
                    progress = kept(st.progress, progressOf.filterKeys { it in visible }.mapValues { it.value.first }),
                    statusKnown = statusRead.intersect(visible),
                    deskSeen = kept(st.deskSeen, st.deskSeen.filterKeys { it in summary }),
                )
            }
        }
        noteDeskLooks()
    }

    /** [old] when [new] holds the same, else [new], which must not change once published. */
    private fun <T> kept(old: T, new: T): T = if (old == new) old else new

    /**
     * Applies [change] to [block]'s records, stamping the time when the state they sum up to is a
     * new one: that is when, say, a program failed, as far as anyone on the phone can know. Call
     * with [statusLock] held.
     */
    private fun changeStatus(block: String, change: (Map<String, ProgramRecord>) -> Map<String, ProgramRecord>) {
        val old = statusRecords[block].orEmpty()
        val next = change(old)
        statusRecords[block] = next
        val now = summarizeStatus(next.values.toList())
        when {
            now == null -> sinceOf -= block
            now.state != summarizeStatus(old.values.toList())?.state -> sinceOf[block] = sinceFor(now)
        }
    }

    /** When [record]'s state began: Rex's stamp on it, or now when it has none. */
    private fun sinceFor(record: ProgramRecord): Long {
        val now = clock()
        return record.updatedAt?.coerceAtMost(now) ?: now
    }

    /** The focused pane of each session's active tab as Rex has it, before the phone's place is put on the view. */
    private val rexFocus = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun noteRexFocus(view: SessionView) {
        val block = view.focusedBlock()?.id
        if (block == null) rexFocus -= view.sessionId else rexFocus[view.sessionId] = block
    }

    /** Whether each other client is a desk app, by client id, as `client.inspect` said. */
    private val desks = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val asking: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Done or failed panes another client took, with the report they had then, until that client is known. */
    private val takes = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()

    /**
     * Another client took [block]: when it is a desk and the pane's report was done or failed by
     * then, the desk looked at that report. Rex.app takes the pane of the tab it shows.
     */
    private fun tookOnDesk(block: String, owner: String) {
        if (owner == _state.value.clientId) return
        val records = _state.value.records[block] ?: return
        if (records.none(::markable)) return
        takes[block] = owner to (seenMark(records) ?: return)
    }

    /**
     * Which done and failed panes a desk has looked at, inferred from what Rex says, since it keeps
     * no seen state: a pane a desk client took after it finished, and the pane that is the session's
     * active one while a desk client owns it. A desk client is one that says it is an app on a
     * computer (`client.inspect`: kind `app`, a platform other than `other`); the phone, another
     * phone and Rex's CLI are not. A desk asleep on that tab counts as having seen it.
     */
    private fun noteDeskLooks() {
        val st = _state.value
        val me = st.clientId ?: return
        val looked = HashMap<String, String>()
        fun desk(owner: String): Boolean? = if (owner == me) false else desks[owner] ?: run { askAbout(owner); null }
        for ((sid, focus) in rexFocus) {
            val block = st.views[sid]?.allBlocks()?.firstOrNull { it.id == focus } ?: continue
            val owner = block.owner ?: continue
            val records = st.records[block.id] ?: continue
            if (records.none(::markable)) continue
            if (desk(owner) == true) looked[block.id] = seenMark(records) ?: continue
        }
        for ((block, take) in takes.entries.toList()) {
            when (desk(take.first)) {
                true -> {
                    looked[block] = take.second
                    takes.remove(block)
                }
                false -> takes.remove(block)
                null -> Unit
            }
        }
        if (looked.isEmpty()) return
        _state.update { s ->
            // A look adds to what the desk saw before, kept to the reports the pane still has.
            val merged = s.deskSeen + looked.filterKeys { it in s.blockStatus }.mapNotNull { (block, mark) ->
                mergeMarks(s.deskSeen[block], mark, s.records[block].orEmpty())?.let { block to it }
            }
            if (merged == s.deskSeen) s else s.copy(deskSeen = merged)
        }
    }

    /** Asks Rex what [client] is, once; a client Rex no longer knows is no desk. */
    private fun askAbout(client: String) {
        if (!asking.add(client)) return
        val scope = runnerScope ?: return
        scope.launch {
            val desk = try {
                val info = rpc("client.inspect", JSONObject().put("client_id", client)).optJSONObject("client")?.optJSONObject("info")
                val platform = info?.optNullableString("platform")
                info?.optNullableString("kind") == "app" && platform != null && platform != "other"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            desks[client] = desk
            asking.remove(client)
            noteDeskLooks()
        }
    }

    private fun forgetRemovedBlocks(blocks: Collection<String>) = synchronized(statusLock) {
        val visible = _state.value.views.values.flatMap { it.allBlocks() }.map { it.id }.toSet()
        for (block in blocks) {
            if (block in visible) continue
            statusRead -= block
            statusRecords -= block
            sinceOf -= block
            pwds -= block
            processCwds -= block
            processHomes -= block
            foregrounds -= block
            titleOf -= block
            progressOf -= block
            reportedDuringRead -= block
            releasedBlocks -= block
            closingHere -= block
            paneOwners.forget(block)
        }
        publishStatus()
    }

    private fun dropSession(id: String) {
        val removed = _state.value.views[id]?.allBlocks()?.map { it.id }.orEmpty()
        attachSequences.remove(id)
        _state.update {
            val rest = it.sessions.filter { s -> s.id != id }
            val view = if (it.view?.sessionId == id) null else it.view
            it.copy(
                sessions = rest,
                views = it.views - id,
                viewsRefreshed = it.viewsRefreshed - id,
                view = view,
                activeSessionId = if (it.activeSessionId == id) rest.firstOrNull()?.id else it.activeSessionId,
                closed = it.closed?.takeIf { c -> c.sessionId != id },
            )
        }
        places.remove(id)
        rexFocus.remove(id)
        pendingActionFocus.remove(id)
        forgetRemovedBlocks(removed)
    }

    private suspend fun refreshSessionListLocked(client: RexClient) {
        // attach_all explicitly documents the response sequence as the membership snapshot
        // watermark. It preserves existing individual attachments.
        val reply = client.callWithSequence("session.attach_all", JSONObject().put("event_scope", "all"))
        requireCurrent(client)
        val sessions = parseSessions(reply.payload.optJSONArray("sessions"))
        val ids = sessions.map { it.id }.toSet()
        val oldIds = _state.value.sessions.map { it.id }
        oldIds.filter { it !in ids }.forEach(::dropSession)
        listSequence = reply.sequence?.let { maxOf(listSequence ?: Long.MIN_VALUE, it) } ?: listSequence
        _state.update { st ->
            val labels = sessions.associate { it.id to it.label }
            val views = st.views.mapValues { (id, view) -> view.copy(label = labels[id] ?: view.label) }
            st.copy(sessions = sessions, views = views, view = st.view?.let { views[it.sessionId] })
        }
        // Already holding structure: do not launch child requests that need this same mutex.
        for (session in sessions) if (session.id !in state.value.views) refreshViewLocked(client, session.id)
    }

    private suspend fun refreshView(sid: String) {
        val client = liveClient()
        structure.withLock {
            requireCurrent(client)
            if (state.value.sessions.any { it.id == sid }) refreshViewLocked(client, sid)
        }
    }

    private suspend fun refreshViewLocked(client: RexClient, sid: String) {
        val viewPayload = try {
            client.call("session.view", JSONObject().put("session_id", sid))
        } catch (e: RexCallException) {
            if (e.code == "session_not_found" || e.code == "not_found") {
                requireCurrent(client)
                trace("session $sid: ${e.code} during refreshView; dropping")
                dropSession(sid)
                return
            }
            throw e
        }
        requireCurrent(client)
        val view = parseView(viewPayload)
        if (view.sessionId != sid || state.value.sessions.none { it.id == sid }) return
        applyView(view)
    }

    /**
     * Mirrors a focus change the server just accepted. The change carries the revision the call
     * returned, so a view fetched before it cannot overwrite it, while any later change still does.
     */
    private fun showLocally(change: (SessionView) -> SessionView?) {
        _state.update { st ->
            val next = st.view?.let(change) ?: return@update st
            st.copy(view = next, views = st.views + (next.sessionId to next))
        }
    }

    private fun applyView(fromRex: SessionView) {
        if (fromRex.sessionId.isEmpty()) return
        val previous = state.value.views[fromRex.sessionId]
        val refreshed = fromRex.sessionId in _state.value.viewsRefreshed
        if (refreshed && previous != null && fromRex.revision < previous.revision) return
        if (state.value.sessions.none { it.id == fromRex.sessionId }) return
        if (fromRex.allBlocks().any { it.id !in statusRead }) statusWake.trySend(Unit)
        // If a server action just spawned a new pane in this session (e.g. Leaf opening beside),
        // switch the phone's place to that new pane without disturbing normal desktop focus isolation.
        val pendingFocus = pendingActionFocus[fromRex.sessionId]
        if (pendingFocus != null) {
            if (pendingFocus.expiresAtNanos?.let { System.nanoTime() - it > 0L } == true) {
                pendingActionFocus.remove(fromRex.sessionId, pendingFocus)
            } else {
                val allIds = fromRex.allBlocks().map { it.id }
                val created = fromRex.focusedBlock()?.id?.takeIf { it !in pendingFocus.existingBlocks }
                    ?: allIds.firstOrNull { it !in pendingFocus.existingBlocks }
                if (created != null) {
                    places[fromRex.sessionId] = created
                    pendingActionFocus.remove(fromRex.sessionId, pendingFocus)
                }
            }
        }
        // A pane the phone was on that has closed gives the place back to Rex's choice.
        val place = places[fromRex.sessionId]
        if (place != null && fromRex.allBlocks().none { it.id == place }) places.remove(fromRex.sessionId)
        val view = fromRex.placedAt(places[fromRex.sessionId])
        noteRexFocus(fromRex)
        // A view can lag behind an owner change the events already named; it only fills in gaps.
        paneOwners.noteOwners(view.allBlocks().associate { block -> block.id to block.owner })
        val oldBlocks = _state.value.views[view.sessionId]?.allBlocks()?.map { it.id }.orEmpty()
        _state.update {
            val known = if (refreshed) it.views[view.sessionId]?.revision ?: -1 else -1
            if (view.revision < known || it.sessions.none { session -> session.id == view.sessionId }) return@update it
            val views = it.views + (view.sessionId to view)
            val active = it.activeSessionId == view.sessionId || it.activeSessionId == null
            it.copy(
                views = views,
                viewsRefreshed = it.viewsRefreshed + view.sessionId,
                view = if (active) view else it.view,
                activeSessionId = it.activeSessionId ?: view.sessionId,
                closed = closedBy(it, view),
                sessions = mergeSession(it.sessions, ListedSession(view.sessionId, view.label)),
            )
        }
        forgetRemovedBlocks(oldBlocks)
    }

    /**
     * What the screen says once [next] replaces the shown view: that the pane it showed is gone,
     * when nobody here asked for that. A pane the phone closed itself moves on to what is left.
     */
    private fun closedBy(st: PocketState, next: SessionView): ClosedPane? {
        val before = st.view?.takeIf { it.sessionId == next.sessionId } ?: return st.closed
        // Already closed: the note stays until the person moves on, whatever Rex shows meanwhile.
        if (st.closed?.sessionId == next.sessionId) return st.closed
        val shown = before.focusedBlock() ?: return st.closed
        if (next.allBlocks().any { it.id == shown.id }) return st.closed
        // Only looked at: this runs inside a state update, which can run more than once when two
        // changes race - Rex tells a close before it answers it - and a second run must still know
        // the phone closed the pane itself. [forgetRemovedBlocks] drops it once the view has it gone.
        if (shown.id in closingHere) return st.closed
        val tab = before.activeWindow()?.id
        // A program that ended a while ago left its pane open (it failed at once, or the pane keeps
        // its program's end on screen); then it was closed by someone, not by the exit.
        val exit = exits[shown.id]?.takeIf { System.nanoTime() - it.second <= EXIT_CLOSES_NS }?.first
        return ClosedPane(next.sessionId, shown.id, tabClosed = next.windows.none { it.id == tab }, exit = exit)
    }

    /** A program ended: remembered for the note of the pane's closing, or added to the note already up. */
    private fun onChildExited(block: String, body: JSONObject) {
        val now = System.nanoTime()
        exits.values.removeIf { now - it.second > EXIT_CLOSES_NS }
        val exit = PaneExit(body.optInt("exit_code", -1), body.optNullableString("error"))
        exits[block] = exit to now
        // The pane's stream can end before this event arrives, and the note go up first.
        _state.update { st ->
            val closed = st.closed
            if (closed != null && closed.blockId == block && closed.exit == null) st.copy(closed = closed.copy(exit = exit)) else st
        }
    }

    /**
     * The shown pane's bytes, for as long as this flow is collected: Rex's snapshot of it first,
     * then its output as it comes. Taking the pane, so Rex sizes it for this phone, and sizing it
     * happen here too, because all three belong to watching it. Ending the collection stops it.
     */
    fun watchPane(blockId: String): Flow<TerminalFeed> = flow {
        if (blockId.isBlank()) return@flow
        var backoff = MIN_BACKOFF_MS
        var targetSession = _state.value.activeSessionId
        while (true) {
            // A data connection needs a ticket from the control connection: while that one is down,
            // asking for a pane only spins. This waits for it to come back.
            val live = _state.first {
                it.phase == Phase.Live && (it.activeSessionId == null ||
                    targetSession?.let { sid -> it.activeSessionId != sid } == true ||
                    it.view?.sessionId == it.activeSessionId)
            }
            val sid = live.activeSessionId
            if (targetSession != null && sid != targetSession) return@flow
            if (sid == null) {
                // Nothing to watch until a session is open; the connection may still be coming up.
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(PANE_RETRY_MAX_MS)
                continue
            }
            targetSession = sid
            val view = live.view ?: return@flow
            if (view.sessionId != sid || view.allBlocks().none { it.id == blockId }) return@flow
            val pane = sid to blockId
            watchedPanes += pane
            try {
                coroutineScope {
                    // The picture is what the person is waiting for, so its stream is asked for at
                    // once; taking the pane and sizing it run beside it rather than in front of it.
                    // All three wait for the connection to be attached, though: that is what a
                    // ticket and a pane call need, and a refusal here costs the stream its whole
                    // retry cycle - the wait a pane used to sit through after the app came back.
                    attached.first { it }
                    val ownerJob = launch {
                        // Taking and sizing the pane follow the control connection: a resume keeps
                        // this phone's claim, a fresh client starts without one, and the first
                        // snapshot of either names the owner - so both run again when it comes back.
                        // A pane is taken on sight, unless the user handed this one back: then it
                        // stays the desktop's until they ask for it again - every time it is shown.
                        attached.collectLatest { up ->
                            if (!up) return@collectLatest
                            if (blockId in releasedBlocks) {
                                if (_state.value.owning || !_state.value.released) markReleased()
                            } else {
                                if (_state.value.released) _state.update { it.copy(released = false) }
                                ensureOwned(sid, blockId)
                            }
                            // collectLatest cancels it with the span, so a reconnect replaces the
                            // loop instead of adding a second one that sizes the pane as well.
                            sizeLoop(sid, blockId)
                        }
                    }
                    // Let go after a minute with the app away, and taken up again on its return.
                    val stream = TerminalStream(
                        { endpoint },
                        httpFactory,
                        trace,
                        visible = active,
                        heard = { streamHeardNanos = System.nanoTime() },
                    ) { ticket(sid, blockId) }
                    streams += stream
                    try {
                        stream.feeds().collect { emit(it) }
                    } finally {
                        ownerJob.cancel()
                        streams -= stream
                        stream.close()
                    }
                }
            } catch (e: CancellationException) {
                trace("pane $blockId: no longer watched")
                throw e
            } catch (e: DroppedStream) {
                trace("pane $blockId: ${e.message}")
                // A closed pane ends its stream with a fatal close (4000 / REJECT_CLOSED);
                // that is normal when closing a pane, not a problem to warn about or retry.
                if (e.fatal) return@flow
                note(e.toProblem())
            } catch (e: RexCallException) {
                trace("pane $blockId: ${e.code} ${e.message}")
                // The pane or its session is gone; watching it again cannot help.
                if (e.code == "not_found" || e.code == "session_not_found") return@flow
                note(e.toProblem())
            } catch (e: ConnectionDroppedException) {
                trace("pane $blockId: ${e.message}")
            } catch (e: NotReadyException) {
                trace("pane $blockId: ${e.message}")
            } catch (e: Exception) {
                trace("pane $blockId: ${e.javaClass.simpleName}: ${e.message}")
                note(e.toProblem())
            } finally {
                watchedPanes -= pane
            }
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(PANE_RETRY_MAX_MS)
        }
    }

    /**
     * Applies the phone's size to the pane whenever it changes, while this phone owns it. The loop
     * waits for news - a new size, or the pane becoming sizeable (owned, shown) - instead of polling.
     */
    private suspend fun sizeLoop(sid: String, blockId: String) = coroutineScope {
        launch {
            _state.map { Triple(it.owning, it.activeSessionId, it.view?.focusedBlock()?.id) }
                .distinctUntilChanged()
                .collect { sizeSync.wake() }
        }
        sizeSync.run(
            attached = attached,
            canResize = {
                blockId !in releasedBlocks && _state.value.owning &&
                    _state.value.activeSessionId == sid && _state.value.view?.focusedBlock()?.id == blockId
            },
            refused = { size, e ->
                trace("pane $blockId: Rex refused the size ${size.cols}x${size.rows} (${e.status} ${e.code}: ${e.message}); sent again on a new size")
            },
            sendResize = { size ->
                // Sized by the program that made the block: a Viewer or a File browser on Rex 1.1.0
                // refuses the terminal's resize. Read on each call: a reconnect can reach a newer Rex.
                val creator = _state.value.view?.allBlocks()?.firstOrNull { it.id == blockId }?.creator
                rpc(
                    resizeMethod(liveClient().welcome?.apiServerRevision ?: 0, creator),
                    JSONObject().put("session_id", sid).put("block_id", blockId).put(
                        "args",
                        JSONObject()
                            .put("columns", size.cols)
                            .put("rows", size.rows)
                            .put("cell_width_px", size.cellWidthPx)
                            .put("cell_height_px", size.cellHeightPx),
                    ),
                )
            },
        )
    }

    /**
     * A one-time ticket for a new stream on this pane, once the connection has attached: asked for
     * before that, Rex refuses it, and the stream then waits out its backoff while the pane stays
     * empty - the wait a pane used to sit through after the app came back.
     */
    private suspend fun ticket(sid: String, blockId: String): String {
        attached.first { it }
        val payload = rpc(
            "data.connect",
            JSONObject()
                .put("session_id", sid)
                .put("block_id", blockId)
                .put("data_ref_id", "terminal")
                .put("subprotocol", TerminalStream.PROTOCOL),
        )
        return payload.getString("ticket")
    }

    /**
     * Shows the pane as this phone's, or takes it.
     *
     * A pane this phone is already showing keeps its holder when only the connection comes back:
     * a desktop that took it meanwhile keeps it, and the phone shows the desktop's screen until
     * Take over is tapped. Choosing the pane is what takes it from another client.
     */
    private suspend fun ensureOwned(sid: String, block: String) {
        val pane = sid to block
        val yield = ownership.withLock {
            val client = liveClient()
            if (state.value.activeSessionId != sid) throw NotReadyException("Terminal session changed")
            val me = client.welcome?.clientId ?: throw NotReadyException("Not connected yet")
            val decision = paneOwners.onShown(
                me, block, released = block in releasedBlocks, takeFromOthers = shownPane != pane,
            )
            val result = when (decision) {
                OwnershipDecision.Owned -> {
                    adoptOwned(client, sid, block)
                    markOwned()
                    sizeSync.invalidate()
                    false
                }
                OwnershipDecision.Claim -> {
                    try {
                        takePaneLocked(sid, block)
                    } catch (e: Exception) {
                        // No answer came back, so the claim may be sent again on the next change.
                        paneOwners.abandonClaim(block)
                        throw e
                    }
                    false
                }
                OwnershipDecision.Yield -> true
                // Released, or a claim for this pane is already on the wire: its answer decides.
                OwnershipDecision.Idle -> false
            }
            // A showing is established only once this attempt got an answer, so a failed one is
            // retried as a showing and a reconnect finds the pane already established.
            shownPane = pane
            result
        }
        if (yield) yieldPane(sid, block)
    }

    /**
     * Caller holds ownership. Rex already names this phone the pane's owner - a claim made for it,
     * or one that outlived the connection - so it is tracked as one of this phone's claims. The
     * pane held before is let go by name: a disown without block_ids reaches every pane of the
     * session, including this one, which Rex has just handed over. What else this phone may hold
     * is still released when the terminal is left.
     */
    private suspend fun adoptOwned(client: RexClient, sid: String, block: String) {
        if (ownedBlock != block || ownedSession != sid) {
            releaseTrackedClaim(client)
            requireCurrent(client)
            ownedBlock = block
            ownedSession = sid
        }
        claimConfirmed = true
    }

    /** Takes the pane, after which Rex applies this phone's size to it instead of the old owner's. */
    private suspend fun takePane(sid: String, block: String) {
        ownership.withLock { takePaneLocked(sid, block) }
    }

    /** Caller holds [ownership]. */
    private suspend fun takePaneLocked(sid: String, block: String) {
        if (block in releasedBlocks) {
            // A release or a yield got in first: nothing was asked of Rex, so nothing is pending.
            paneOwners.claimSettled(block, null)
            markReleased()
            return
        }
        val client = liveClient()
        if (state.value.activeSessionId != sid) throw NotReadyException("Terminal session changed")
        // The claim is for the pane a new one of this phone replaces; it is asked again once the
        // new pane is on screen, and then for whatever is shown.
        arriving?.let { (s, b) -> if (s == sid && b != block) throw NotReadyException("A new pane is on its way") }
        if (ownedBlock != block || ownedSession != sid) {
            releaseAllClaims(client, keepSession = sid)
        }
        requireCurrent(client)
        if (state.value.phase != Phase.Live || state.value.activeSessionId != sid) {
            throw NotReadyException("Retired terminal target")
        }
        // Record the claim before dispatch. A timeout or cancellation cannot prove that Rex did
        // not process own_block; retirement must still attempt to disown this exact pane.
        ownedBlock = block
        ownedSession = sid
        claimConfirmed = false
        // Take over enters here without a showing to open the claim; doing it again is a no-op.
        paneOwners.openClaim(block)
        val reply = try {
            mutationCall(
                client, "session.own_block",
                JSONObject()
                    .put("session_id", sid)
                    .put("block_ids", JSONArray().put(block))
                    .put("mode", "take"),
            )
        } catch (e: Exception) {
            // No answer: the claim is no longer on the wire, so a later showing may send it again.
            paneOwners.abandonClaim(block)
            throw e
        }
        val me = client.welcome?.clientId
        val owner = reply.payload.optJSONArray("blocks")?.let { blocks ->
            (0 until blocks.length())
                .mapNotNull { blocks.optJSONObject(it) }
                .firstOrNull { it.optNullableString("block_id") == block }
                ?.optNullableString("owner")
        }
        // Rex names the owner after the take, so its answer says whether the pane was this
        // phone's. A server that leaves the list out is taken at its word, as it was before.
        // A change that named another client after this claim took effect outranks the answer.
        val settledOwner = paneOwners.claimSettled(block, owner ?: me)
        if (block in releasedBlocks) {
            releaseTrackedClaim(client)
            markReleased()
            return
        }
        if (me != null && settledOwner != null && settledOwner != me) {
            trace("pane $block: take did not win; $settledOwner has it")
            releasedBlocks.add(block)
            markReleased()
            releaseTrackedClaim(client)
            return
        }
        claimConfirmed = true
        sizeSync.invalidate()
        markOwned()
    }

    /**
     * Hands the shown pane back to the desktop, and stops taking it back: the desktop then gives it
     * its own size and keyboard. The stream stays open, so the phone keeps showing the pane. The
     * release outlives this screen; it belongs to the pane until Take over.
     */
    suspend fun releasePane() {
        val (sid, block) = requireBlock()
        trace("pane $block: release asked")
        // Marked before the lock, so an own_block already in flight sees it and gives the pane back.
        releasedBlocks.add(block)
        markReleased()
        ownership.withLock {
            if (possibleScriptClaims || possibleImplicitClaims.isNotEmpty()) {
                releaseAllClaims(clientRef.get(), keepSession = sid)
            } else if (ownedBlock == block && ownedSession == sid) {
                releaseTrackedClaim(clientRef.get())
            } else {
                // No tracked claim on this pane; explicitly leaving its line is still safe.
                rpc("session.disown_block", JSONObject().put("session_id", sid)
                    .put("block_ids", JSONArray().put(block)))
            }
            sizeSync.invalidate()
            markReleased()
        }
    }

    /** Takes a released pane back, and starts keeping it at this phone's size again. */
    suspend fun takeOver() {
        val (sid, block) = requireBlock()
        trace("pane $block: take over asked")
        releasedBlocks.remove(block)
        takePane(sid, block)
    }

    private fun markOwned() {
        trace("pane: owned")
        _state.update { it.copy(owning = true, released = false) }
    }

    private fun markReleased() {
        if (!_state.value.released) trace("pane: released")
        _state.update { it.copy(owning = false, released = true) }
    }

    /**
     * Rex reported that a block's owner changed. The event names the new owner, the one before and
     * why, and it arrives for every change, so it is the authority here rather than a poll or a
     * view fetched in its wake. The shown pane is handed back when another client has it, shown as
     * owned when this phone does, and nothing is done to a block the person is not looking at.
     */
    private suspend fun onBlockOwnerChanged(sid: String, payload: JSONObject) {
        val change = parseOwnerChange(payload) ?: return
        val me = clientRef.get()?.welcome?.clientId ?: return
        applyOwnerToView(sid, change.blockId, change.owner)
        if (change.reason == OwnerReason.Take) change.owner?.let { tookOnDesk(change.blockId, it) }
        noteDeskLooks()
        val st = _state.value
        val pane = sid to change.blockId
        val shown = pane in watchedPanes && st.activeSessionId == sid &&
            st.view?.focusedBlock()?.id == change.blockId
        val decision = paneOwners.onOwnerChanged(
            me, change.blockId, shown, released = change.blockId in releasedBlocks, change = change,
        )
        if (!shown) return
        when (decision) {
            OwnershipDecision.Owned -> {
                trace("pane ${change.blockId}: owned")
                markOwned()
                // Rex applies this phone's size again now that the pane is its own.
                sizeSync.invalidate()
            }
            OwnershipDecision.Yield -> {
                trace("pane ${change.blockId}: ${change.owner} has it (${change.reason}); handing it back")
                yieldPane(sid, change.blockId)
            }
            // The pane became free - another client let it go, or this one lost its claim.
            OwnershipDecision.Claim -> claimPane(sid, change.blockId)
            OwnershipDecision.Idle -> {
                // Nobody owns the pane this phone was holding: it lost the claim without a
                // release, so it must stop showing the pane as its own.
                if (change.owner == null && _state.value.owning) {
                    ownership.withLock { clearTrackedClaim() }
                    trace("pane ${change.blockId}: no owner (${change.reason}); not this phone's")
                    markReleased()
                }
            }
        }
    }

    /** Claims the shown pane this phone decided to take; [takePane] records the claim first. */
    private fun claimPane(sid: String, block: String) {
        val scope = runnerScope ?: return
        scope.launch {
            try {
                takePane(sid, block)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                trace("pane $block: claim failed: ${e.message}")
                // Nothing was won, so the screen must not keep showing the pane as this phone's.
                if (_state.value.owning) markReleased()
            }
        }
    }

    /**
     * Hands a pane another client took back to it, as the desktop does when the phone takes one of
     * its panes. The claim is disowned too: losing ownership does not remove a queued claim on Rex,
     * and one left there would take the pane back as soon as the other client looked away.
     */
    private fun yieldPane(sid: String, block: String) {
        // Marked before the lock, so an own_block already in flight sees it and gives the pane back.
        releasedBlocks.add(block)
        if (_state.value.activeSessionId == sid && _state.value.view?.focusedBlock()?.id == block) {
            markReleased()
        }
        val client = clientRef.get() ?: return
        val scope = runnerScope ?: return
        scope.launch {
            ownership.withLock {
                // A take over that landed after this yield was queued wins: its pane is not ours
                // to disown any more.
                if (block in releasedBlocks && ownedBlock == block && ownedSession == sid) {
                    releaseTrackedClaim(client)
                }
            }
            sizeSync.invalidate()
        }
    }

    /** Keeps the cached view's owner truthful without a round trip that could name the old one. */
    private fun applyOwnerToView(sid: String, block: String, owner: String?) {
        _state.update { st ->
            val view = st.views[sid] ?: return@update st
            if (view.allBlocks().none { it.id == block }) return@update st
            val updated = view.withOwner(block, owner)
            st.copy(
                views = st.views + (sid to updated),
                view = if (st.view?.sessionId == sid) updated else st.view,
            )
        }
    }

    private suspend fun disownQuietly() {
        ownership.withLock { releaseAllClaims(clientRef.get()) }
    }

    /**
     * Reads each pane's status and directory once, the first time it is in a known view; after that
     * Rex's events keep them current. Over a slow tailnet every call is a round trip, so polling
     * them used to fill the one control connection and push the user's own calls back by seconds.
     * Only the panes of sessions no status event is known to come from are read again, a status
     * call each on a slow timer ([sweepStatus]).
     */
    private suspend fun statusLoop() {
        var lastSweep = System.nanoTime()
        var failedSweeps = 0
        while (true) {
            combine(active, watching) { visible, watched -> visible || watched }.first { it }
            // Retry missing views as well as missing status reads. An initial view failure
            // must not leave a host's session absent until the next reconnect.
            val missing = _state.value.let { st -> st.sessions.map { it.id }.filter { it !in st.viewsRefreshed } }
            if (missing.isNotEmpty()) loadSessionViews(missing)
            val state = _state.value
            val shown = state.view?.sessionId
            // The shown session first: those are the panes a person is about to look at.
            val order = state.views.entries.sortedBy { if (it.key == shown) 0 else 1 }
            var read = false
            for ((sid, view) in order) {
                for (block in view.allBlocks()) {
                    if (block.id in statusRead) continue
                    if (block.creator != null && block.creator != "com.superlogical.terminal") {
                        statusRead += block.id
                        read = true
                        continue
                    }
                    readStatus(sid, block.id)
                    read = true
                }
            }
            if (read) publishStatus()
            // Panes whose news may not come as events are read again, every few seconds on screen
            // and once a minute behind it, backing off while the reads fail.
            val every = sweepInterval(failedSweeps)
            var wait = STATUS_IDLE_MS
            if (unheardPanes().isNotEmpty()) {
                val since = (System.nanoTime() - lastSweep) / 1_000_000
                if (since >= every) {
                    failedSweeps = if (sweepStatus()) 0 else failedSweeps + 1
                    lastSweep = System.nanoTime()
                    wait = sweepInterval(failedSweeps)
                } else {
                    wait = every - since
                }
            }
            // New panes appear with a view; the wait ends early when one does.
            withTimeoutOrNull(wait.coerceIn(STATUS_MIN_WAIT_MS, STATUS_IDLE_MS)) { statusWake.receive() }
        }
    }

    private fun sweepInterval(failed: Int): Long {
        val base = if (active.value) statusSweepMs else STATUS_SWEEP_AWAY_MS
        return (base shl failed.coerceAtMost(4)).coerceAtMost(STATUS_SWEEP_MAX_MS)
    }

    /** Terminal panes already read once in sessions this connection may not hear status events of. */
    private fun unheardPanes(): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for ((sid, view) in _state.value.views) {
            if (sid in attachedSessions || sid in heardStatusFrom) continue
            for (block in view.allBlocks()) {
                if (block.id !in statusRead) continue
                if (block.creator != null && block.creator != "com.superlogical.terminal") continue
                out += sid to block.id
            }
        }
        return out
    }

    /**
     * Reads again what each unheard pane's program reports, and its session's view, so a tab never
     * opened on the phone still has its state on the home. Rex has no call that answers for many
     * panes, so the calls go out together, one round trip in all. True when any was answered.
     */
    private suspend fun sweepStatus(): Boolean = coroutineScope {
        val panes = unheardPanes()
        val views = panes.map { it.first }.distinct().map { sid ->
            async {
                try {
                    refreshView(sid)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
            }
        }
        val reads = panes.map { (sid, block) -> async { pollStatus(sid, block) } }
        val answered = (reads + views).map { it.await() }
        publishStatus()
        answered.isEmpty() || answered.any { it }
    }

    /**
     * One pane's first read: what its program reports, where its shell is, what runs in front and
     * what title it set. The four are asked together; after this, events keep each of them current.
     */
    private suspend fun readStatus(sid: String, block: String) {
        val reported = StatusReadUpdates()
        synchronized(statusLock) { reportedDuringRead[block] = reported }
        fun args() = JSONObject().put("session_id", sid).put("block_id", block).put("args", JSONObject())
        try {
            coroutineScope {
                val status = async { rpc("com.superlogical.terminal.program_status", args()) }
                val pwd = async { rpc("com.superlogical.terminal.pwd", args()) }
                val process = async { runCatching { rpc("com.superlogical.terminal.process", args()) }.getOrNull() }
                val title = async { runCatching { rpc("com.superlogical.terminal.title", args()) }.getOrNull() }
                val records = parseProgramRecords(status.await()).associateBy { it.id }
                val dir = reportedPwd(pwd.await())
                val foreground = process.await()
                val titleReply = title.await()
                // An event that landed while this was in flight is newer than the answer; it wins.
                synchronized(statusLock) {
                    // A read started before a pane was removed must not repopulate its cache.
                    if (readIsStale(sid, block, reported)) return@coroutineScope
                    storeRecords(block, records, reported)
                    if ("pwd_changed" !in reported.events) {
                        if (dir == null) pwds -= block else pwds[block] = dir
                    }
                    if (foreground != null) {
                        val home = foreground.optNullableString("home")?.takeIf { it.isNotBlank() }
                        if (home == null) processHomes -= block else processHomes[block] = home
                        if ("process_changed" !in reported.events) {
                            val program = foregroundProgram(foreground)
                            if (program == null) foregrounds -= block else foregrounds[block] = program
                        }
                        // A process event can name a program without knowing its directory yet.
                        if (!reported.processCwdChanged) {
                            val cwd = processCwd(foreground)
                            if (cwd == null) processCwds -= block else processCwds[block] = cwd
                        }
                    }
                    if (titleReply != null && "title_changed" !in reported.events) {
                        val named = programTitle(titleReply)
                        if (named == null) titleOf -= block else titleOf[block] = named
                    }
                    statusRead += block
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Left unread, so the next sweep asks again; sweeps are a wake or half a minute apart.
        } finally {
            synchronized(statusLock) {
                if (reportedDuringRead[block] === reported) reportedDuringRead -= block
            }
        }
    }

    /**
     * One pane's program status read again, and its title when no record says the program works or
     * asks: a spinner in it is how some agents say they work once Rex dropped their record
     * ([withTitleWork]). A status event that lands meanwhile still wins. True when Rex answered.
     */
    private suspend fun pollStatus(sid: String, block: String): Boolean {
        val reported = StatusReadUpdates()
        synchronized(statusLock) { reportedDuringRead[block] = reported }
        fun args() = JSONObject().put("session_id", sid).put("block_id", block).put("args", JSONObject())
        try {
            val records = parseProgramRecords(rpc("com.superlogical.terminal.program_status", args())).associateBy { it.id }
            val titleReply = if (records.values.none { it.state == "working" || it.state == "blocked" }) {
                runCatching { rpc("com.superlogical.terminal.title", args()) }.getOrNull()
            } else {
                null
            }
            synchronized(statusLock) {
                if (!readIsStale(sid, block, reported)) {
                    storeRecords(block, records, reported)
                    if (titleReply != null && "title_changed" !in reported.events) {
                        val named = programTitle(titleReply)
                        if (named == null) titleOf -= block else titleOf[block] = named
                    }
                }
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        } finally {
            synchronized(statusLock) {
                if (reportedDuringRead[block] === reported) reportedDuringRead -= block
            }
        }
    }

    /**
     * Whether a read of [block] in [sid] is not to be kept: a newer read started or the connection
     * began again since it did, or the pane is gone. Call with [statusLock] held.
     */
    private fun readIsStale(sid: String, block: String, reported: StatusReadUpdates): Boolean =
        reportedDuringRead[block] !== reported ||
            _state.value.views[sid]?.allBlocks()?.none { it.id == block } != false

    /**
     * Keeps [records], a read of [block], except for what an event reported while the read was in
     * flight. The event describes one record, not the entire pane snapshot: the read's untouched
     * records stay, and the event's replacement or deletion of each id it changed is kept. Call with
     * [statusLock] held.
     */
    private fun storeRecords(block: String, records: Map<String, ProgramRecord>, reported: StatusReadUpdates) {
        val eventRecords = statusRecords[block].orEmpty()
        val before = summarizeStatus(eventRecords.values.toList())?.state
        val stored = records.toMutableMap().apply {
            for (id in reported.programRecordIds) {
                val eventRecord = eventRecords[id]
                if (eventRecord == null) remove(id) else put(id, eventRecord)
            }
        }
        statusRecords[block] = stored
        // The time a state began comes with its record; from a Rex that stamps none, a state that
        // was already there (or changed while the phone was away) has no time.
        val now = summarizeStatus(stored.values.toList())
        when {
            now?.updatedAt != null -> sinceOf[block] = sinceFor(now)
            before != now?.state -> sinceOf -= block
        }
    }

    /**
     * One call on the control connection. Calls are not queued behind each other: Rex runs them
     * side by side and matches each answer to its request, so over a tailnet with a second of round
     * trip, a pane opening no longer waits for whatever else the app was asking. A caller that
     * depends on an earlier answer awaits it, as every sequence here does; only typed input has an
     * order Rex must keep, and it has its own queue.
     */
    private fun liveClient(): RexClient =
        clientRef.get()?.takeIf { attached.value && state.value.phase == Phase.Live }
            ?: throw NotReadyException("Not connected yet")

    private fun requireCurrent(client: RexClient) {
        if (clientRef.get() !== client || !attached.value ||
            synchronized(resumeLock) { abandonedClient === client }) {
            throw ConnectionDroppedException("Obsolete control connection", null)
        }
    }

    // A transport timeout or cancellation does not prove the server did not execute a mutation.
    // Retire the old client rather than resume its potentially unacknowledged effects.
    private suspend fun mutationCall(client: RexClient, method: String, payload: JSONObject?): ControlReply {
        requireCurrent(client)
        try {
            val reply = client.callWithSequence(method, payload)
            requireCurrent(client)
            return reply
        } catch (e: RexCallException) {
            // A server-side script can fail after partially executing its actions.
            // Treat its timeout/error as uncertain, just like a lost reply.
            if (method == "client.key" || e.code == "timeout" || e.code == "internal") {
                abandonControl(client)
            }
            throw e
        } catch (e: Exception) {
            abandonControl(client)
            throw e
        }
    }

    private suspend fun rpc(method: String, payload: JSONObject?): JSONObject {
        val client = liveClient()
        val sent = System.nanoTime()
        try {
            val result = when (method) {
                "session.new_window", "session.new_split" -> ownership.withLock {
                    requireCurrent(client)
                    val sid = payload?.optNullableString("session_id")
                        ?: throw NotReadyException("Missing session for layout mutation")
                    possibleImplicitClaims += sid
                    mutationCall(client, method, payload).payload.also { made ->
                        made.optJSONArray("block_ids")?.optString(0)?.takeIf { it.isNotEmpty() }?.let { arriving = sid to it }
                    }
                }
                "block.close", "session.close_window", "session.set_label",
                "session.set_window_label", "session.set_block_label" ->
                    mutationCall(client, method, payload).payload
                else -> client.call(method, payload)
            }
            requireCurrent(client)
            return result
        } finally {
            trace("rpc $method took ${(System.nanoTime() - sent) / 1_000_000}ms")
        }
    }

    private fun requireSession(): String =
        _state.value.activeSessionId ?: throw NotReadyException("No open session")

    private fun requireBlock(): Pair<String, String> {
        val st = state.value
        val sid = st.activeSessionId ?: throw NotReadyException("No open session")
        val block = st.view?.takeIf { it.sessionId == sid }?.focusedBlock()?.id
            ?: throw NotReadyException("No terminal in this window")
        return sid to block
    }

    private fun mergeSession(list: List<ListedSession>, item: ListedSession): List<ListedSession> {
        val idx = list.indexOfFirst { it.id == item.id }
        if (idx < 0) return list + item
        return list.map { if (it.id == item.id) item else it }
    }
}

/** First wait before a connection attempt is retried, and the wait after a connection that was up. */
private const val MIN_BACKOFF_MS = 400L

private const val MAX_BACKOFF_MS = 8_000L

/**
 * The longest wait between attempts away from the screen after [failures] failed attempts in a
 * row: a minute at first, then 5 minutes once the host has been off for about ten minutes, then
 * 15 minutes after about an hour. A network change and the screen coming back still try at once.
 */
internal fun awayBackoffCap(failures: Int): Long = when {
    failures < AWAY_SLOWER_AFTER -> MAX_AWAY_BACKOFF_MS
    failures < AWAY_SLOWEST_AFTER -> 5 * 60_000L
    else -> 15 * 60_000L
}

/** The longest wait between attempts while the app is away at first: a minute, so a host that is off costs little. */
private const val MAX_AWAY_BACKOFF_MS = 60_000L

/** About 2 minutes of doubling to the minute, then 8 tries a minute apart. */
private const val AWAY_SLOWER_AFTER = 18

/** Then 10 tries 5 minutes apart. */
private const val AWAY_SLOWEST_AFTER = 28

/** Longest wait between the status reader's sweeps; a new pane in a view ends it sooner. */
private const val STATUS_IDLE_MS = 30_000L

/** How often panes Rex may send no status events for are read again: on screen, and behind it. */
private const val STATUS_SWEEP_MS = 12_000L

private const val STATUS_SWEEP_AWAY_MS = 60_000L

/** The longest wait between those reads while they fail. */
private const val STATUS_SWEEP_MAX_MS = 120_000L

private const val STATUS_MIN_WAIT_MS = 250L

/** Wait before the screen tries its pane again, after the connection or the stream let go. */
private const val PANE_RETRY_MAX_MS = 5_000L

/**
 * How long a call may take when the app comes back before its connection counts as dead. A tailnet
 * relay abroad answers in well under a second, so this leaves room for a slow path but not for the
 * half-minute a dead socket takes to be noticed otherwise.
 */
private const val LIVENESS_MS = 4_000L

/**
 * How long the check on screen waits for its answer. Generous: a relayed tailnet path (Netbird's
 * relay, Tailscale's DERP) can hold an answer behind a tab's snapshot for several seconds, and a
 * connection replaced for that showed Reconnecting on a tap of a tab. Anything heard from the host
 * meanwhile counts as an answer (see [PocketSession.answers]); a dead connection hears nothing.
 */
private const val LIVENESS_CHECK_MS = 15_000L

/**
 * How often, on screen, the control connection is asked a quick question. The WebSocket ping
 * follows Rex's 120 s schedule (a 30 s one kept a tailnet's 3 s path heartbeat running all night),
 * so this is what finds a dead connection quickly while someone looks.
 */
private const val LIVENESS_EVERY_MS = 30_000L

/** How long a freshly started dial is kept on return before being treated as stuck. */
private const val FRESH_DIAL_GRACE_NS = 1_500_000_000L

/** How long a `client.action` may wait while a user answers a `rex.ui` prompt (default 300s + action limit). */
private const val SERVER_ACTION_TIMEOUT_MS = 360_000L

/** Grace window after a server action finishes to follow a detached pane split (such as `leaf rex place`). */
private const val ACTION_FOCUS_WINDOW_NS = 3_000_000_000L

/**
 * The most of a pane's output Copy output and Share output take: what a clip or a share can carry.
 * Android parcels text as UTF-16, so this is at most 256 KiB of the ~1 MiB a Binder transaction holds.
 */
const val MAX_TEXT_BYTES = 128 * 1024

/** How much of a pane's text one call reads: Rex's default for `blob_read`. */
private const val TEXT_PART_BYTES = 48 * 1024
/** How soon after its program's exit a pane closing is taken to be closed by that exit. */
private const val EXIT_CLOSES_NS = 5_000_000_000L
/** OSC 9;4 as Rex sends it in a desktop notification: a progress state 0-4 and, for most, a value. */
private val OSC_PROGRESS = Regex("4;[0-4](;\\d*)?")

private fun String.firstCodePoint(): Int =
    if (isEmpty()) 0 else codePointAt(0)
