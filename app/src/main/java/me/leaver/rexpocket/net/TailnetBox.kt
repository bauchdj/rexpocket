package me.leaver.rexpocket.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import me.leaver.rexpocket.BuildConfig
import me.leaver.rexpocket.core.AwayCheck
import me.leaver.rexpocket.core.IdentityGap
import me.leaver.rexpocket.core.IdentitySupport
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.TailnetIdentityRules
import me.leaver.rexpocket.core.TailnetPath
import me.leaver.rexpocket.core.parseTailnetPath
import me.leaver.rexpocket.core.parseTailnetState
import me.leaver.rexpocket.core.peerFor
import me.leaver.rexpocket.diagnostics.Diagnostics
import java.io.File
import java.net.Authenticator
import java.net.PasswordAuthentication
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Android's SOCKS Socket implementation asks the process authenticator for RFC 1929 credentials. */
internal object TailnetProxyAuth : Authenticator() {
    private val passwords = ConcurrentHashMap<Int, String>()

    init {
        setDefault(this)
    }

    fun register(port: Int, password: String) {
        passwords[port] = password
    }

    fun forget(port: Int) {
        passwords.remove(port)
    }

    override fun getPasswordAuthentication(): PasswordAuthentication? {
        if (requestingProtocol != "SOCKS5" || requestingSite?.hostAddress != "127.0.0.1") return null
        return passwords[requestingPort]?.let { PasswordAuthentication("rexpocket", it.toCharArray()) }
    }
}

/** Tag shared by the tailnet diagnostics; `adb logcat -s RexPocketTS` shows the node's own log. */
const val LOG_TAG = "RexPocketTS"

/** What a running node tells its box: one line of its log, and that its state changed. */
interface NodeEvents {
    fun log(line: String)
    fun stateChanged()
}

/**
 * A node as the box uses it, whichever backend it is. The state and ping answers are the JSON
 * every backend reports; see [parseTailnetState] and [parseTailnetPath].
 */
interface RunningNode {
    val proxyPort: Int

    /** The password of the proxy's RFC 1929 login; the user name is fixed. */
    val proxyPassword: String
    fun state(): String
    fun ping(ip: String, timeoutMillis: Int): String

    /** Why the last dial to [host] through the proxy failed; empty when it worked or long ago. */
    fun dialError(host: String): String
    fun networkChanged()
    fun close()
}

/**
 * The part of a tailnet node the backends share: starting and stopping it with its SOCKS5 proxy,
 * reading its state into [status] and its peers, measuring a path, and telling it when the phone's
 * network changes. A backend only opens its own node and says how its platform hooks work.
 *
 * Nothing here touches VpnService: the node runs in userspace, the phone keeps its own network,
 * and only the sockets this app opens for Rex go through the tunnel. That is why the backend's own
 * app does not have to run, and why this composes with whatever VPN the phone already uses.
 */
abstract class TailnetBox(protected val context: Context, private val backend: TailnetBackend) : TailnetNode {
    /** The backend's name, for the diagnostics and the errors it shows. */
    protected val name: String get() = backend.displayName

    /**
     * Opens the node for [config], with the hostname already cleaned up. Throws when it cannot;
     * the message shown for that is [failureMessage]'s.
     */
    protected abstract fun open(config: TailnetConfig, hostname: String, events: NodeEvents): RunningNode

    /** The message shown for a node that could not start. */
    protected open fun failureMessage(e: Exception): String = e.message?.ifBlank { null } ?: "$name could not start"

    /** Where account [profile] keeps its login, or null for a backend that keeps no accounts. */
    protected open fun profileDirectory(profile: String): File? = null

    private val _status = MutableStateFlow(TailscaleStatus())
    override val status: StateFlow<TailscaleStatus> = _status

    @Volatile private var node: RunningNode? = null
    @Volatile private var running: TailnetConfig? = null
    @Volatile private var port: Int = 0

    override val proxyPort: Int get() = port

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    /** Reads the node's state off its callback, one read at a time, coalescing a burst. */
    private val reader = Executors.newSingleThreadExecutor { Thread(it, "tailnet-state") }
    private val readPending = AtomicBoolean(false)

    private val events = object : NodeEvents {
        override fun log(line: String) {
            if (BuildConfig.DEBUG) Log.d(LOG_TAG, "$name: $line")
        }

        override fun stateChanged() = readState()
    }

    /**
     * Starts the node for [config] and returns the SOCKS5 port, or reuses the running one when the
     * config has not changed. Blocking: call from an IO dispatcher.
     */
    @Synchronized
    override fun start(config: TailnetConfig): Int {
        running?.let {
            if (it.sameNode(config) && it.profile == config.profile && node != null) {
                Diagnostics.event(LOG_TAG, "$name: reusing the node on port $port (hostname=${config.hostname.ifBlank { "default" }})")
                return port
            }
            Diagnostics.event(LOG_TAG, "$name: restarting the node: config changed (hostname=${config.hostname.ifBlank { "default" }})")
        }
        Diagnostics.event(LOG_TAG, "$name: starting the node (hostname=${config.hostname.ifBlank { "default" }})")
        stopLocked()
        val started = try {
            open(config, sanitizeHostname(config.hostname).ifBlank { defaultHostname() }, events)
        } catch (e: Exception) {
            throw TailnetException(failureMessage(e), e)
        }
        node = started
        running = config
        val bound = started.proxyPort
        // A node with no proxy has no port to log in to.
        if (bound > 0) TailnetProxyAuth.register(bound, started.proxyPassword)
        port = bound
        // No state of its own yet: the node says whether it needs a sign-in or connects straight away.
        _status.value = TailscaleStatus()
        watchNetwork()
        readState()
        return port
    }

    /** Each peer's MagicDNS name, and its short host name, to its first tailnet address. */
    @Volatile private var peers: Map<String, String> = emptyMap()
        set(value) {
            field = value
            _peerNames.value = value.keys
        }

    private val _peerNames = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Whether the node can route to [host] yet: a `100.x` address always, a MagicDNS name once the
     * netmap lists that peer. The node reports Running before its first netmap arrives, and a name
     * dialed in that gap fails in its DNS, which reaches the app as a SOCKS "general failure".
     */
    override fun knows(host: String): Boolean = peerFor(host, peers) != null

    override suspend fun awaitPeer(host: String, timeoutMs: Long): Boolean =
        withTimeoutOrNull(timeoutMs) { _peerNames.first { peerFor(host, peers) != null } } != null

    /**
     * How this phone's node reaches [host], from a few pings: straight over UDP, through a peer
     * relay, or through a relay server. A tailnet name is looked up among the peers the node
     * knows; a `100.x` address is pinged as it is. Blocking: call from an IO dispatcher.
     */
    override fun probePath(host: String): TailnetPath {
        val current = node ?: return TailnetPath.Unreachable("the node is not running")
        val ip = peerFor(host, peers) ?: return TailnetPath.Unreachable("$host is not a peer of this tailnet")
        // The first ping often still goes through a relay while the direct path is being set up;
        // the last one says where the traffic settled.
        var last: TailnetPath = TailnetPath.Unreachable("no answer")
        repeat(PROBE_PINGS) {
            last = runCatching { parseTailnetPath(current.ping(ip, PROBE_WAIT_MS)) }
                .getOrElse { TailnetPath.Unreachable(it.message ?: "ping failed") }
            if (last is TailnetPath.Direct) return last
        }
        return last
    }

    override fun dialError(host: String): String? {
        val current = node ?: return null
        // The Netbird proxy resolves a peer's name before it dials, so its failure is under the address.
        val names = listOfNotNull(host.substringAfterLast('@'), peerFor(host, peers)).distinct()
        return names.firstNotNullOfOrNull { name ->
            runCatching { current.dialError(name) }.getOrNull()?.takeIf { it.isNotBlank() }
        }
    }

    /**
     * Tells the node its network changed under it: it takes fresh sockets and finds its paths
     * again, at once instead of when its own monitor polls - which on Android is every few
     * minutes, since apps get no netlink. This throws the direct paths away and the connection
     * falls back to a relay until they are found again, so it is only for a network that really
     * changed; [reason] says which one it was, for the report.
     */
    override fun resetNetwork(reason: String) {
        val current = node ?: return
        Diagnostics.event(LOG_TAG, "$name: resetting the node's paths: $reason")
        away.reset(networkFingerprint())
        runCatching { current.networkChanged() }.onFailure { Diagnostics.event(LOG_TAG, "$name: network reset failed: ${it.message}") }
    }

    private val away = AwayCheck()

    override fun leave() {
        if (node == null) return
        val network = networkFingerprint()
        away.leave(network)
        Diagnostics.event(LOG_TAG, "$name: app left the screen on ${networkLabel()}")
    }

    /**
     * The app is back. The node kept running, so its paths are good unless the network moved
     * while the app was away; only then are they found again.
     */
    override fun returned() {
        if (node == null) return
        val network = networkFingerprint()
        when (away.returned(network)) {
            AwayCheck.Verdict.Unchanged -> Diagnostics.event(LOG_TAG, "$name: app back on the same network: the node's paths stay")
            AwayCheck.Verdict.Changed -> resetNetwork("app back on a different network (${networkLabel()})")
            AwayCheck.Verdict.Offline -> Diagnostics.event(LOG_TAG, "$name: app back with no network: waiting for one")
        }
    }

    /**
     * The default network as the report may show it: which network and what kind. Its addresses
     * stay out - the report only masks IPv4, and a phone's own IPv6 address names its owner.
     */
    private fun networkLabel(): String {
        val manager = connectivity ?: return "no network"
        val network = manager.activeNetwork ?: return "no network"
        val caps = manager.getNetworkCapabilities(network)
        val kind = listOf(
            NetworkCapabilities.TRANSPORT_WIFI to "wifi",
            NetworkCapabilities.TRANSPORT_CELLULAR to "cellular",
            NetworkCapabilities.TRANSPORT_ETHERNET to "ethernet",
            NetworkCapabilities.TRANSPORT_VPN to "vpn",
        ).filter { caps?.hasTransport(it.first) == true }.joinToString("+") { it.second }
        return "network $network ${kind.ifEmpty { "unknown" }}"
    }

    /** Identity and addresses of the default network, or null without one. Compared, never logged. */
    private fun networkFingerprint(): String? {
        val manager = connectivity ?: return null
        val network = manager.activeNetwork ?: return null
        val addresses = manager.getLinkProperties(network)?.linkAddresses.orEmpty().map { it.toString() }.sorted()
        return "$network ${addresses.joinToString(",")}"
    }

    @Synchronized
    override fun stop() {
        if (node != null) Diagnostics.event(LOG_TAG, "$name: stopping the node on port $port")
        runCatching { stopLocked() }.onFailure { Diagnostics.event(LOG_TAG, "$name: stop failed: ${it.message}") }
    }

    @Synchronized
    override fun forgetProfile(profile: String) {
        val dir = profileDirectory(profile) ?: return
        // Never the login of the node that runs: it is stopped first.
        if (node != null && running?.let { profileDirectory(it.profile) } == dir) return
        // The account's login and node key go with it; nothing of it is read or logged.
        if (dir.exists()) dir.deleteRecursively()
        Diagnostics.event(LOG_TAG, "$name: an account's login was removed")
    }

    /**
     * The file of an account's directory that holds its node's identity (what the settings backup
     * seals), or null for a backend that keeps it somewhere this app cannot read.
     */
    protected open val identityFile: String? get() = null

    override fun identitySupport(): IdentitySupport =
        if (identityFile != null && profileDirectory("") != null) IdentitySupport.Yes else IdentitySupport.No(IdentityGap.NotInBuild)

    override fun hasIdentity(profile: String): Boolean? {
        val f = identityPath(profile) ?: return null
        return f.isFile && f.length() > 0
    }

    override fun readIdentity(profile: String): ByteArray? {
        val f = identityPath(profile) ?: return null
        if (!f.isFile || f.length() == 0L || f.length() > TailnetIdentityRules.MAX_BYTES) return null
        return runCatching { f.readBytes() }.getOrNull()
    }

    /** Under the box's lock, as [start] is: a node cannot start on the directory while it is written. */
    @Synchronized
    override fun restoreIdentity(profile: String, data: ByteArray) {
        val file = identityFile ?: throw TailnetException("$name cannot restore a node's identity here")
        val dir = profileDirectory(profile) ?: throw TailnetException("$name cannot restore a node's identity here")
        if (node != null && running?.let { profileDirectory(it.profile) } == dir) throw TailnetException("$name is running this account")
        val target = File(dir, file)
        if (target.isFile && target.length() > 0) throw TailnetException("$name already holds an identity for this account")
        if (!dir.isDirectory && !dir.mkdirs()) throw TailnetException("$name could not make the account's directory")
        // Whole or not at all: a half-written identity would be a broken login.
        val temp = File(dir, "$file.restore")
        try {
            temp.writeBytes(data)
            if (!temp.renameTo(target)) throw TailnetException("$name could not write the identity")
        } catch (e: java.io.IOException) {
            throw TailnetException("$name could not write the identity", e)
        } finally {
            temp.delete()
        }
        Diagnostics.event(LOG_TAG, "$name: an account's identity was put back")
    }

    private fun identityPath(profile: String): File? {
        val file = identityFile ?: return null
        return File(profileDirectory(profile) ?: return null, file)
    }

    /**
     * Stops the node off the caller's thread; closing it talks to the control plane. A failure
     * here must not reach the default handler: that would kill the app over a stop it wanted.
     */
    override fun stopAsync() {
        Thread({
            runCatching { stop() }.onFailure { Diagnostics.event(LOG_TAG, "$name: stop failed: ${it.message}") }
        }, "$name-stop").start()
    }

    private fun stopLocked() {
        unwatchNetwork()
        val current = node
        node = null
        running = null
        if (port != 0) TailnetProxyAuth.forget(port)
        port = 0
        peers = emptyMap()
        _status.value = TailscaleStatus()
        runCatching { current?.close() }
    }

    /** Reads the node's state into [status] and the peer map, once per burst of changes. */
    private fun readState() {
        if (!readPending.compareAndSet(false, true)) return
        reader.execute {
            readPending.set(false)
            val current = node ?: return@execute
            val json = runCatching { current.state() }.getOrElse {
                _status.value = _status.value.copy(text = it.message.orEmpty())
                return@execute
            }
            if (node !== current) return@execute
            val snapshot = parseTailnetState(json)
            peers = snapshot.peerAddresses
            val authUrl = if (isHttpsLink(snapshot.authUrl)) snapshot.authUrl else ""
            val next = TailscaleStatus(
                backendState = snapshot.backendState,
                authUrl = authUrl,
                networkName = snapshot.networkName,
                loginLinkRejected = snapshot.authUrl.isNotBlank() && authUrl.isEmpty(),
                self = snapshot.self,
                peers = snapshot.peers,
                health = snapshot.health,
            )
            // Logged when what a report needs changed, not on every path or handshake the peers make.
            if (summary(next) != summary(_status.value)) Diagnostics.event(LOG_TAG, "$name: node ${summary(next)}")
            if (next.loginLinkRejected && !_status.value.loginLinkRejected) {
                Diagnostics.event(LOG_TAG, "$name: the login link is not HTTPS: not opened")
            }
            _status.value = next
        }
    }

    /** The state, the device count and what is wrong, for the diagnostics: names and addresses are left out. */
    private fun summary(s: TailscaleStatus): String {
        val online = s.peers.count { it.online == true }
        return "state ${s.backendState.ifBlank { "-" }} self=${s.self != null} peers=${s.peers.size}" +
            (if (s.peers.any { it.online != null }) " online=$online" else "") +
            (if (s.health.isNotEmpty()) " health=${s.health.size}" else "")
    }

    // The node's own monitor polls; the app hears about a new network at once and passes it on.
    @Volatile private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private fun watchNetwork() {
        val manager = connectivity ?: return
        if (networkCallback != null) return
        val links = LinkChanges()
        val cb = object : ConnectivityManager.NetworkCallback() {
            // Android follows each new default network's onAvailable with its link properties, and
            // calls this again for every change of them: DNS servers, routes, a rotated IPv6
            // privacy address. Only a new network, interface or address set is worth a rebind.
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                if (links.changed(linkKey(network, linkProperties))) resetSoon.poke()
            }
        }
        runCatching { manager.registerDefaultNetworkCallback(cb) }.onSuccess { networkCallback = cb }
    }

    /**
     * A burst of link changes (a hand-over, then the addresses settling) is one rebind, made
     * [LinkChanges.DEBOUNCE_MS] after the last, off the callback's thread: the node's reset waits
     * on its own rebind and STUN.
     */
    private val resetSoon = Debounce(LinkChanges.DEBOUNCE_MS) { resetter.execute { resetNetwork("link changed") } }
    private val resetter by lazy { Executors.newSingleThreadExecutor { Thread(it, "tailnet-reset") } }

    private fun unwatchNetwork() {
        resetSoon.cancel()
        val cb = networkCallback ?: return
        networkCallback = null
        runCatching { connectivity?.unregisterNetworkCallback(cb) }
    }

    /** The network under any VPN: the one with internet and no VPN transport, preferring the default. */
    @Suppress("DEPRECATION") // allNetworks lists networks a callback has not reported yet.
    protected fun underlyingNetwork(): Network? {
        val manager = connectivity ?: return null
        fun usable(network: Network): Boolean {
            val caps = manager.getNetworkCapabilities(network) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
        val active = manager.activeNetwork
        if (active != null && usable(active)) return active
        return manager.allNetworks.firstOrNull(::usable)
    }

    /** The phone's connectivity manager, for a node that has to describe the phone's networks. */
    protected val connectivityManager: ConnectivityManager? get() = connectivity

    companion object {
        /** Pings in one probe: the direct path usually takes a second or two to be found. */
        private const val PROBE_PINGS = 5

        /** How long one ping may take; a relay hop from behind a proxy can be well over a second. */
        private const val PROBE_WAIT_MS = 4_000
    }
}

/** Tailscale only accepts lowercase letters, digits and dashes in a node name. */
fun sanitizeHostname(raw: String): String = raw.lowercase()
    .map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }
    .joinToString("")
    .trim('-')
    .take(63)

/** Node name Tailscale registers when the settings leave the hostname empty. */
fun defaultHostname(): String = sanitizeHostname(
    listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }.joinToString("-"),
).ifBlank { "rexpocket" }
