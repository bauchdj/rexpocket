package me.leaver.rexpocket.net

import java.io.File

/**
 * What the user filled in for the built-in Netbird node. [setupKey] is needed the first time a node
 * joins and comes from the dialog only; it is never stored, and the node's registration is kept
 * once it has joined, so it may be blank afterwards. [managementUrl] is blank for Netbird Cloud.
 */
data class NetbirdConfig(
    val setupKey: String,
    override val hostname: String,
    val managementUrl: String,
) : TailnetConfig {
    // The setup key was used once to join: it is not a reason to start the node again.
    override fun sameNode(other: TailnetConfig): Boolean =
        other is NetbirdConfig && other.hostname == hostname && other.managementUrl == managementUrl
}

/**
 * Where the Netbird node keeps its registration (config.json) and state. An installed app finds
 * its join again only while this stays where it was.
 */
internal fun netbirdStateDirectory(filesDir: File): File = File(filesDir, "netbird")
