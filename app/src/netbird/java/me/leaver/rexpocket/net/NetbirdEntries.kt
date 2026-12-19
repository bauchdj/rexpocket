package me.leaver.rexpocket.net

import android.content.Context
import me.leaver.rexpocket.core.TailnetBackend

/** The Netbird node of this build, which links the library that has it. See -Prexpocket.netbird. */
internal fun netbirdEntries(context: Context): List<TailnetEntry> =
    listOf(TailnetEntry(TailnetBackend.Netbird, NetbirdBox(context)) { NetbirdBox.available() })
