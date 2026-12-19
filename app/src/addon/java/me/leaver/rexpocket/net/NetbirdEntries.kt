package me.leaver.rexpocket.net

import android.content.Context
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.net.addon.NetbirdAddonBox

/**
 * The Netbird node of this build: the add-on's, a separate app the app binds, so the app itself
 * carries no Netbird. See -Prexpocket.netbird for the build with Netbird built in instead.
 */
internal fun netbirdEntries(context: Context): List<TailnetEntry> =
    listOf(TailnetEntry(TailnetBackend.NetbirdAddon, NetbirdAddonBox(context)))
