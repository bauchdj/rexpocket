package me.leaver.rexpocket.data

import android.content.Context
import me.leaver.rexpocket.core.BackgroundHosts
import me.leaver.rexpocket.core.HostBackground
import org.json.JSONArray
import org.json.JSONObject

/**
 * Each host's background choices (Settings › Background connections): kept beside the hosts, in
 * the same preferences, under a key of their own. A host with the defaults has no entry; a deleted
 * host's entry is dropped when it is next read against the list.
 */
class BackgroundStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("rexpocket", Context.MODE_PRIVATE)

    fun hosts(): BackgroundHosts = decodeBackground(prefs.getString(KEY_BACKGROUND, null))

    fun setHosts(next: BackgroundHosts) {
        // Committed, not applied: Android may start the app again without a screen at any moment,
        // and that start reads this to decide what to connect.
        prefs.edit().putString(KEY_BACKGROUND, encodeBackground(prefs.getString(KEY_BACKGROUND, null), next)).commit()
    }

    internal companion object {
        const val KEY_BACKGROUND = "background.hosts"
    }
}

internal fun decodeBackground(raw: String?): BackgroundHosts {
    val root = parse(raw) ?: return BackgroundHosts()
    val hosts = buildMap {
        for (id in root.keys()) {
            val h = root.optJSONObject(id) ?: continue
            val muted = h.optJSONArray("muted")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotEmpty) }.toSet() }.orEmpty()
            put(id, HostBackground(stay = h.optBoolean("stay", true), always = h.optBoolean("always", false), muted = muted))
        }
    }
    return BackgroundHosts(hosts.filterValues { !it.isDefault })
}

/**
 * [raw] with the stay, always and muted choices of [next] written into it. What else an entry holds is left
 * as it is, so a build that keeps more per host than this one does not lose it here.
 */
internal fun encodeBackground(raw: String?, next: BackgroundHosts): String {
    val root = parse(raw) ?: JSONObject()
    for (id in root.keys().asSequence().toList()) {
        val entry = root.optJSONObject(id)
        if (entry == null) {
            root.remove(id)
            continue
        }
        if (id !in next.hosts) {
            entry.remove("stay")
            entry.remove("always")
            entry.remove("muted")
        }
        if (entry.length() == 0) root.remove(id)
    }
    for ((id, choices) in next.hosts) {
        val entry = root.optJSONObject(id) ?: JSONObject().also { root.put(id, it) }
        entry.put("stay", choices.stay).put("always", choices.always)
        if (choices.muted.isEmpty()) entry.remove("muted") else entry.put("muted", JSONArray(choices.muted.toList()))
    }
    return root.toString()
}

private fun parse(raw: String?): JSONObject? = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
