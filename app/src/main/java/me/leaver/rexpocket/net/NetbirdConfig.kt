package me.leaver.rexpocket.net

import me.leaver.rexpocket.core.TailnetBackend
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
    override val profile: String = "",
) : TailnetConfig {
    // The setup key was used once to join: it is not a reason to start the node again.
    override fun sameNode(other: TailnetConfig): Boolean =
        other is NetbirdConfig && other.hostname == hostname && other.managementUrl == managementUrl && other.profile == profile
}

/**
 * Where the Netbird node keeps its registration (config.json) and state. An installed app finds
 * its join again only while this stays where it was.
 */
internal fun netbirdStateDirectory(filesDir: File): File = File(filesDir, "netbird")

/**
 * Where account [profile] keeps its registration: the first account (blank, or the backend's key)
 * in [netbirdStateDirectory], as before accounts; another one beside it, under `netbird-profiles/`.
 */
internal fun netbirdProfileDirectory(filesDir: File, profile: String): File =
    if (profile.isBlank() || profile == TailnetBackend.Netbird.storageKey) {
        netbirdStateDirectory(filesDir)
    } else {
        File(filesDir, "netbird-profiles/" + sanitizeHostname(profile).ifBlank { "account" })
    }
