package me.leaver.rexpocket.net

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import me.leaver.rexpocket.core.IdentityGap
import me.leaver.rexpocket.core.IdentitySupport
import me.leaver.rexpocket.core.StreamDialer
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.TailnetPath
import me.leaver.rexpocket.core.TailnetPeer
import me.leaver.rexpocket.core.TailnetSelf

/**
 * What a node reports about itself: its own state machine, a login link when one is needed, the
 * device it is on the network as, the network's other devices, and what it says is wrong.
 */
data class TailscaleStatus(
    val backendState: String = "",
    val text: String = "",
    val authUrl: String = "",
    val networkName: String = "",
    /** The node printed a login link that is not HTTPS; the app does not open it. */
    val loginLinkRejected: Boolean = false,
    val self: TailnetSelf? = null,
    val peers: List<TailnetPeer> = emptyList(),
    val health: List<String> = emptyList(),
) {
    /**
     * Whether the node has its device list: it runs and the network told it who it is. Before that
     * an empty list says nothing about whether a name is on the tailnet.
     */
    val peersKnown: Boolean get() = backendState == "Running" && self != null
}

/** What a node is started with. Each backend takes its own credential and settings. */
sealed interface TailnetConfig {
    val hostname: String

    /**
     * The account the node runs: its login is in a directory of its own. Blank, or the backend's
     * key, is the first account, in the directory the app always used.
     */
    val profile: String get() = ""

    /**
     * Whether [other] is the same node: the same settings, whatever credential it was started with.
     * A credential that was used once to join is not a reason to start the node again.
     */
    fun sameNode(other: TailnetConfig): Boolean = this == other
}

/**
 * What the user filled in for the built-in Tailscale node: an auth key is optional, the login is
 * otherwise interactive. [controlUrl] is a custom control server, blank for Tailscale's own.
 */
data class TailscaleConfig(
    val authKey: String,
    override val hostname: String,
    val controlUrl: String = "",
    override val profile: String = "",
) : TailnetConfig

class TailnetException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** [TailnetNode.keepsAccounts] of a node whose accounts are its own: always. */
private val AlwaysKeepsAccounts: StateFlow<Boolean> = MutableStateFlow(true)

/**
 * A network node the app runs itself, and the SOCKS5 proxy on loopback that dials through it. The
 * Rex connection of a host on the tailnet is pointed at that proxy. Only one node runs at a time.
 */
interface TailnetNode {
    /** Live node state, so the home screen can say whether it still needs a login. */
    val status: StateFlow<TailscaleStatus>

    /** Port of the local SOCKS5 proxy while the node runs, 0 otherwise. */
    val proxyPort: Int

    /**
     * How a node with no proxy is dialed instead: the Netbird add-on dials in its own process.
     * Null for a node with a SOCKS5 proxy.
     */
    val dialer: StreamDialer? get() = null

    /** Whether the node can route to [host] yet: an address always, a name once the netmap lists it. */
    fun knows(host: String): Boolean

    /** Waits until [knows] says yes, for at most [timeoutMs]; true when it did. */
    suspend fun awaitPeer(host: String, timeoutMs: Long): Boolean

    /** How this phone's node reaches [host]. Blocking: call from an IO dispatcher. */
    fun probePath(host: String): TailnetPath

    /**
     * Why the node's last dial to [host] failed, in the node's words, or null when it did not
     * fail or the node does not say. A SOCKS reply only says that a dial failed.
     */
    fun dialError(host: String): String?

    /**
     * Tells the node its network changed under it, so it finds its paths again at once. [reason]
     * says which change it was, for the report.
     */
    fun resetNetwork(reason: String)

    /** The app left the screen: remember the network the node's paths were found on. */
    fun leave()

    /** The app is back: the node finds its paths again only if the network moved while it was away. */
    fun returned()

    /** Starts the node for [config] and returns the SOCKS5 port, or reuses the running one. Blocking. */
    fun start(config: TailnetConfig): Int

    /** Stops the node and its proxy. */
    fun stop()

    /** Stops the node off the caller's thread; closing it can talk to the control plane. */
    fun stopAsync()

    /**
     * Whether the tailnet control's watchdog restarts this node when it stays starting with its
     * control connection failing ([me.leaver.rexpocket.core.nodeTrouble]): a node that does not
     * recover from that by itself. Off for a node that follows the network on its own.
     */
    val watched: Boolean get() = false

    /**
     * Deletes the login of account [profile], which is not running: the account was removed, or
     * its sign-in forgotten. A node that keeps no accounts has nothing to delete.
     */
    fun forgetProfile(profile: String) = Unit

    /**
     * Whether this node can hand its identity over and take it back on this phone: what the
     * settings backup's "Include tailnet identity" needs. A node that cannot says why.
     */
    fun identitySupport(): IdentitySupport = IdentitySupport.No(IdentityGap.NotInBuild)

    /** Whether account [profile] holds a node identity here; null when this node cannot say. Blocking. */
    fun hasIdentity(profile: String): Boolean? = null

    /**
     * Account [profile]'s node identity as the backend keeps it, or null when it has none or it is
     * not one a backup may carry. A secret: it is sealed at once and never logged. Blocking.
     */
    fun readIdentity(profile: String): ByteArray? = null

    /**
     * Puts [data], an identity [readIdentity] gave, back as account [profile]'s, so it comes back as
     * the same node. Throws [TailnetException] for an account whose node runs and for one that
     * already holds an identity: never overwritten. Blocking.
     */
    fun restoreIdentity(profile: String, data: ByteArray): Unit =
        throw TailnetException("This backend cannot restore a node's identity here")

    /**
     * Whether the node can keep several accounts right now, beside [TailnetBackend.accounts]: a
     * node run by another app keeps them only once that app is of a version that does.
     */
    val keepsAccounts: StateFlow<Boolean> get() = AlwaysKeepsAccounts
}

/** One backend the app can run: its [node], and whether this build can run it. */
class TailnetEntry(
    val backend: TailnetBackend,
    val node: TailnetNode,
    val available: () -> Boolean = { true },
)

/**
 * The nodes the app can run, one per backend. [of] is the one place a backend is registered; a
 * test hands in its own, since the real nodes need the Go library, which only a phone loads.
 */
class TailnetNodes(entries: List<TailnetEntry>) {
    private val byBackend: Map<TailnetBackend, TailnetEntry> = entries.associateBy { it.backend }

    init {
        require(TailnetBackend.Tailscale in byBackend) { "the Tailscale node is always registered" }
    }

    /** The node of [backend]; one that is not registered falls back to Tailscale. */
    operator fun get(backend: TailnetBackend): TailnetNode =
        (byBackend[backend] ?: byBackend.getValue(TailnetBackend.Tailscale)).node

    /** Every registered backend, in [TailnetBackend] order. */
    val registered: List<TailnetBackend> get() = TailnetBackend.entries.filter { it in byBackend }

    /** The backends this build can run, in [TailnetBackend] order. */
    val available: List<TailnetBackend> get() = registered.filter { byBackend.getValue(it).available() }

    /** Every registered node, so all of them can be stopped. */
    val all: List<TailnetNode> get() = registered.map { byBackend.getValue(it).node }

    companion object {
        fun of(context: Context): TailnetNodes = TailnetNodes(
            listOf(TailnetEntry(TailnetBackend.Tailscale, TailscaleBox(context))) + netbirdEntries(context),
        )
    }
}
