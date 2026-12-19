package me.leaver.rexpocket.net

import android.content.Context

/** The Netbird node of this build: none, so the app offers Tailscale only. See -Prexpocket.netbird. */
@Suppress("UNUSED_PARAMETER")
internal fun netbirdEntries(context: Context): List<TailnetEntry> = emptyList()
