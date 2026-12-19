package me.leaver.rexpocket.net

import android.content.Context
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.go.netbird.Netbird
import me.leaver.rexpocket.go.netbird.Node
import me.leaver.rexpocket.go.netbird.Platform
import java.io.File

/**
 * A Netbird node running inside the app - Netbird's embeddable client, through the `netbird` package
 * of the `tailnet` Go module - and a SOCKS5 proxy on loopback that dials through it. Like the
 * Tailscale node it runs in userspace and never takes the phone's VPN slot. See [TailnetBox] for the
 * lifecycle both share.
 *
 * Netbird's embedded client has no interactive login, so a node joins with a setup key from its
 * dashboard; once joined, the registration is kept and the key is not needed again.
 */
class NetbirdBox(context: Context) : TailnetBox(context, TailnetBackend.Netbird) {
    companion object {
        /** Whether this build of the app has the Netbird node; see tools/build-tailnet.sh. */
        fun available(): Boolean = Netbird.available()
    }

    /** Netbird does not recover by itself from a control connection that keeps failing: the watchdog restarts it. */
    override val watched: Boolean get() = true

    override fun profileDirectory(profile: String): File = netbirdProfileDirectory(context.filesDir, profile)

    // The registration: the WireGuard private key and the peer's config. state.json is only DNS state.
    override val identityFile: String get() = "config.json"

    override fun open(config: TailnetConfig, hostname: String, events: NodeEvents): RunningNode {
        val netbird = config as? NetbirdConfig ?: throw IllegalArgumentException("Netbird needs a Netbird config")
        val node = Netbird.start(
            netbirdProfileDirectory(context.filesDir, netbird.profile).apply { mkdirs() }.absolutePath,
            hostname,
            netbird.setupKey,
            netbird.managementUrl,
            platform(events),
        )
        return NetbirdRunning(node)
    }

    private fun platform(events: NodeEvents): Platform = object : Platform {
        override fun log(line: String) = events.log(line)

        override fun stateChanged() = events.stateChanged()
    }

    private class NetbirdRunning(private val node: Node) : RunningNode {
        override val proxyPort: Int get() = node.proxyPort()
        override val proxyPassword: String get() = node.proxyPassword()
        override fun state(): String = node.state()
        override fun ping(ip: String, timeoutMillis: Int): String = node.ping(ip, timeoutMillis)
        override fun dialError(host: String): String = node.dialError(host)

        // The embedded client has no hook for a new network: it finds its paths again by itself.
        override fun networkChanged() = Unit

        override fun close() = node.close()
    }
}
