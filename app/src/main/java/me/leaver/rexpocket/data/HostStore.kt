package me.leaver.rexpocket.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.leaver.rexpocket.core.AlertPrefs
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.HostRoute
import me.leaver.rexpocket.core.HostRoutes
import me.leaver.rexpocket.core.SecurityPrefs
import me.leaver.rexpocket.core.CtrlCKey
import me.leaver.rexpocket.core.GestureSettings
import me.leaver.rexpocket.core.BarKey
import me.leaver.rexpocket.core.KeyArrangement
import me.leaver.rexpocket.core.Pill
import me.leaver.rexpocket.core.KeyBarMode
import me.leaver.rexpocket.core.PaneEdge
import me.leaver.rexpocket.core.Rotation
import me.leaver.rexpocket.core.ScreenPrefs
import me.leaver.rexpocket.core.TopBarHide
import me.leaver.rexpocket.core.TailscaleMode
import me.leaver.rexpocket.core.TerminalColors
import me.leaver.rexpocket.core.TextScale
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class SavedHost(
    val id: String,
    val label: String,
    val host: String,
    val port: Int,
    val plaintext: Boolean,
    /** Reach this host through the built-in Tailscale node instead of the phone's network. */
    val viaTailscale: Boolean = false,
    /** The tailnet account it is on (TailnetProfile.id); blank follows the account that is active. */
    val tailnetProfile: String = "",
    /** The SSH account when Rex is reached over SSH, empty when Rex listens on a port. */
    val sshUser: String = "",
    val sshPassword: String = "",
    val sshPrivateKey: String = "",
    val sshPassphrase: String = "",
    /** The `SHA256:...` the person confirmed, empty until the first connection asks. */
    val sshHostKey: String = "",
    /**
     * Other addresses of this host, in the order to try them (`ssh://user@host:port`, `ws://` or
     * `wss://`). When [host] cannot be reached, the connection tries these in turn ([HostRoutes]).
     */
    val fallbacks: List<String> = emptyList(),
    /** Try [fallbacks]: off connects by [host] alone. */
    val tryOthers: Boolean = true,
    /**
     * The SSH secrets as the store read them, sealed: [HostStore.list] leaves the three fields
     * above empty and opens them only when asked ([HostStore.withSecrets]). A copy carries this, so
     * a secret it did not change is written back as it was read, opened or not.
     */
    val stored: StoredSecrets? = null,
) {
    val viaSsh: Boolean get() = sshUser.isNotBlank()

    /** A saved secret of this host that the keystore could not open: the connection says so. */
    val secretsUnreadable: Boolean get() = stored?.unreadable == true

    /** The host's own address as a route, first in its [HostRoutes.plan]. */
    fun mainRoute(): HostRoute = HostRoutes.mainRoute(host, port, plaintext, sshUser, viaTailscale)

    /** Every address a connection would try, in order, given the one that worked last. */
    fun routes(lastKey: String? = null, lastAt: Long = 0, now: Long = System.currentTimeMillis()): List<HostRoute> =
        HostRoutes.plan(mainRoute(), fallbacks, sshUser, tryOthers, lastKey, lastAt, now)
}

/**
 * A saved secret as the store read it: its sealed [text], and what it opened to, or null while it
 * is not opened (or could not be). Never logged: [toString] says nothing of either.
 */
class Sealed internal constructor(internal val text: String, internal val opened: String?) {
    override fun equals(other: Any?) = other is Sealed && other.text == text && other.opened == opened
    override fun hashCode() = text.hashCode() * 31 + opened.hashCode()
    override fun toString() = "Sealed"
}

/** A host's sealed password, private key and passphrase; null where it has none saved. */
data class StoredSecrets(
    internal val password: Sealed?,
    internal val privateKey: Sealed?,
    internal val passphrase: Sealed?,
    /** They were opened, and one of them could not be. */
    val unreadable: Boolean = false,
)

/**
 * Settings for reaching tailnet hosts: the built-in node (which [backend], and its name) or the
 * phone's Tailscale app. [controlUrl] is a Tailscale control server and [managementUrl] a Netbird
 * management server; each is blank for the service's own.
 */
data class TailscaleSettings(
    val mode: TailscaleMode = TailscaleMode.BuiltIn,
    val enabled: Boolean = false,
    val hostname: String = "",
    val controlUrl: String = "",
    val backend: TailnetBackend = TailnetBackend.Tailscale,
    val managementUrl: String = "",
)

enum class DesignMode { System, Light, Dark }

/**
 * The size of the app's own text, a step on top of the phone's font size: [System] is Android's
 * size as it is, the others multiply it by [scale]. The terminal keeps its own size (Terminal font
 * size, a pinch on the pane).
 */
enum class TextSize(val scale: Float) {
    System(1f), Percent85(0.85f), Percent115(1.15f), Percent130(1.3f), Percent150(1.5f);

    /**
     * The font scale the app draws at when the phone's own is [systemScale]. This setting takes it
     * no further than [MAX_FONT_SCALE], as far as Android itself goes; a phone already past it stays.
     */
    fun fontScale(systemScale: Float): Float =
        if (this == System) systemScale else (systemScale * scale).coerceAtMost(maxOf(systemScale, MAX_FONT_SCALE))

    companion object {
        const val MAX_FONT_SCALE = 2f
    }
}

enum class TerminalThemePreset {
    Auto,
    MerinoLight,
    SlateDark,
    PureBlack,
    SolarizedLight,
    TokyoNight,
    CatppuccinMocha,
}

/** Whether remote programs may read the device clipboard via OSC 52 / OSC 5522. */
enum class ClipboardReadPolicy { Off, Ask, Always }

/**
 * The saved hosts and the app's settings. SSH secrets are sealed by [secrets] (the Android
 * keystore): [list] and [find] leave them sealed, so the home and every save cost no keystore
 * call, and [withSecrets] opens one host's when a connection or its dialog needs them. One that
 * cannot be opened is never written over: see [SavedHost.stored].
 */
class HostStore(private val prefs: SharedPreferences, private val secrets: SecretBox = SecretBox()) {
    constructor(context: Context, secrets: SecretBox = SecretBox()) :
        this(context.applicationContext.getSharedPreferences("rexpocket", Context.MODE_PRIVATE), secrets)

    /**
     * [host] with its secrets opened: blocking on the keystore, so off the main thread where it can
     * be. One that cannot be opened stays empty and sealed, and [SavedHost.secretsUnreadable] says so;
     * the next call tries again.
     */
    fun withSecrets(host: SavedHost): SavedHost {
        val s = host.stored ?: return host
        var unreadable = false
        fun open(field: Sealed?, value: String): Pair<Sealed?, String> {
            // Not saved, opened already, or changed since: nothing to open.
            if (field == null || field.opened != null || value.isNotEmpty()) return field to value
            val plain = secrets.open(field.text) ?: return (field to value).also { unreadable = true }
            return Sealed(field.text, plain) to plain
        }
        val (password, pw) = open(s.password, host.sshPassword)
        val (privateKey, key) = open(s.privateKey, host.sshPrivateKey)
        val (passphrase, phrase) = open(s.passphrase, host.sshPassphrase)
        return host.copy(
            sshPassword = pw,
            sshPrivateKey = key,
            sshPassphrase = phrase,
            stored = StoredSecrets(password, privateKey, passphrase, unreadable),
        )
    }

    /** Every host with its secrets opened ([withSecrets]): for an import, not for drawing. */
    fun listWithSecrets(): List<SavedHost> = list().map(::withSecrets)

    fun list(): List<SavedHost> {
        val raw = prefs.getString(KEY_HOSTS, "[]") ?: "[]"
        val arr = JSONArray(raw)
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    SavedHost(
                        id = o.optString("id"),
                        label = o.optString("label"),
                        host = o.optString("host"),
                        port = o.optInt("port", 7297),
                        plaintext = o.optBoolean("plaintext", true),
                        viaTailscale = o.optBoolean("viaTailscale", false),
                        tailnetProfile = o.optString("tailnetProfile", ""),
                        sshUser = o.optString("sshUser", ""),
                        sshHostKey = o.optString("sshHostKey", ""),
                        fallbacks = o.optJSONArray("fallbacks")?.let { a -> List(a.length()) { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty(),
                        tryOthers = o.optBoolean("tryOthers", true),
                        stored = storedOf(o),
                    ),
                )
            }
        }.filter { it.id.isNotBlank() && it.host.isNotBlank() }
    }

    private fun storedOf(o: JSONObject): StoredSecrets? {
        fun sealed(name: String) = o.optString(name, "").takeIf { it.isNotEmpty() }?.let { Sealed(it, null) }
        val password = sealed("sshPassword")
        val privateKey = sealed("sshPrivateKey")
        val passphrase = sealed("sshPassphrase")
        return if (password == null && privateKey == null && passphrase == null) null else StoredSecrets(password, privateKey, passphrase)
    }

    fun upsert(host: SavedHost) {
        val next = list().filter { it.id != host.id } + host
        write(next)
    }

    /** Writes [hosts] as the whole list, in their order: an import's changes in one write. */
    fun saveAll(hosts: List<SavedHost>) {
        write(hosts)
    }

    fun delete(id: String) {
        write(list().filter { it.id != id })
        homes.remove(id)
        prefs.edit()
            .remove(lastKey(id))
            .remove(panesKey(id))
            .remove(sessionsKey(id))
            .remove(resizePanesKey(id))
            .remove(routeKey(id))
            .apply()
        decodeConnectedHosts(prefs.getString(KEY_CONNECTED_HOSTS, null))?.let { setConnectedHosts(it - id) }
        importKeyHosts().takeIf { id in it }?.let { setImportKeyHosts(it - id) }
        if (id in monitoringDisabled()) setMonitoringDisabled(monitoringDisabled() - id)
    }

    private val homes = mutableMapOf<String, CachedHome>()

    internal fun cachedHome(hostId: String): CachedHome = homes.getOrPut(hostId) {
        CachedHome.decode(prefs.getString(sessionsKey(hostId), null).orEmpty())
    }

    internal suspend fun setCachedHome(hostId: String, home: CachedHome) {
        val raw = withContext(Dispatchers.Default) { home.encode() }
        homes[hostId] = home
        prefs.edit().putString(sessionsKey(hostId), raw).apply()
    }

    fun lastSession(hostId: String): String? = prefs.getString(lastKey(hostId), null)

    /**
     * The address of [hostId] the last connection was made on ([HostRoute.key]) and when, or null:
     * a connection tries it first while it is recent ([HostRoutes.PREFER_LAST_MS]).
     */
    fun lastRoute(hostId: String): Pair<String, Long>? {
        val raw = prefs.getString(routeKey(hostId), null) ?: return null
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val key = o.optString("key").takeIf { it.isNotBlank() } ?: return null
        return key to o.optLong("at")
    }

    fun setLastRoute(hostId: String, key: String, at: Long) {
        prefs.edit().putString(routeKey(hostId), JSONObject().put("key", key).put("at", at).toString()).apply()
    }

    fun setLastSession(hostId: String, sessionId: String?) {
        prefs.edit().apply {
            if (sessionId.isNullOrBlank()) remove(lastKey(hostId)) else putString(lastKey(hostId), sessionId)
        }.apply()
    }

    /** Host the app should reconnect to when it starts again after being killed. */
    fun lastHost(): String? = prefs.getString(KEY_LAST_HOST, null)

    // Older installs only stored the host and always tried to reopen its terminal.
    fun terminalWasOpen(): Boolean = prefs.getBoolean(KEY_TERMINAL_OPEN, true)

    fun setLastHost(id: String?, terminalOpen: Boolean) {
        prefs.edit().apply {
            putBoolean(KEY_TERMINAL_OPEN, terminalOpen)
            if (id.isNullOrBlank()) remove(KEY_LAST_HOST) else putString(KEY_LAST_HOST, id)
        }.apply()
    }

    fun find(id: String): SavedHost? = list().firstOrNull { it.id == id }

    /**
     * The hosts the person connected and did not disconnect, in the order they were connected: the
     * app connects them all again when it starts. Until a list is written (an app from before it)
     * every host in [saved] counts as connected, except those a Disconnect opted out of.
     */
    fun connectedHosts(saved: Collection<String>): List<String> =
        connectedHostsFrom(prefs.getString(KEY_CONNECTED_HOSTS, null), monitoringDisabled(), saved)

    fun setConnectedHosts(ids: List<String>) {
        prefs.edit().putString(KEY_CONNECTED_HOSTS, encodeConnectedHosts(ids)).apply()
    }

    private fun monitoringDisabled(): Set<String> = prefs.getStringSet(KEY_MONITORING_DISABLED, emptySet()).orEmpty()

    private fun setMonitoringDisabled(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_MONITORING_DISABLED, ids).apply()
    }

    /**
     * The hosts a settings import gave a fresh key because the file's sealed keys were not
     * unlocked, each with a SHA-256 of that key (never the key): the same file unlocked later may
     * replace exactly these keys, and only while they are still the ones the import made.
     */
    fun importKeyHosts(): Map<String, String> {
        val raw = prefs.getString(KEY_IMPORT_KEY_HOSTS, null) ?: return emptyMap()
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        return o.keys().asSequence().associateWith { o.optString(it) }.filterValues { it.isNotEmpty() }
    }

    fun setImportKeyHosts(hosts: Map<String, String>) {
        val edit = prefs.edit()
        if (hosts.isEmpty()) edit.remove(KEY_IMPORT_KEY_HOSTS) else edit.putString(KEY_IMPORT_KEY_HOSTS, JSONObject(hosts).toString())
        edit.apply()
    }

    /** The ids of [importKeyHosts] whose key in [hosts] is still the one the import made. */
    fun keysToRetry(hosts: List<SavedHost>): Set<String> {
        val made = importKeyHosts()
        if (made.isEmpty()) return emptySet()
        return hosts.filter { h -> h.sshPrivateKey.isNotBlank() && made[h.id] == keyDigest(h.sshPrivateKey) }.mapTo(HashSet()) { it.id }
    }

    /** The pane the phone last showed in [sessionId], so reopening the session goes back to it. */
    fun lastPane(hostId: String, sessionId: String): String? =
        panes(hostId).optString(sessionId).takeIf { it.isNotEmpty() }

    /**
     * Remembers the pane shown in [sessionId]. Entries for sessions missing from [alive] are
     * dropped, so destroyed sessions do not pile up.
     */
    fun setLastPane(hostId: String, sessionId: String, blockId: String, alive: Collection<String>) {
        val current = panes(hostId)
        val next = JSONObject()
        current.keys().forEach { key -> if (key in alive) next.put(key, current.getString(key)) }
        next.put(sessionId, blockId)
        val prunedResize = pruneResizePanes(
            prefs.getString(resizePanesKey(hostId), null),
            aliveSessions = alive,
            keepSessionId = sessionId,
        )
        prefs.edit().apply {
            putString(panesKey(hostId), next.toString())
            if (prunedResize == null) remove(resizePanesKey(hostId)) else putString(resizePanesKey(hostId), prunedResize)
        }.apply()
    }

    private fun panes(hostId: String): JSONObject =
        JSONObject(prefs.getString(panesKey(hostId), null) ?: "{}")

    fun tailscale(): TailscaleSettings {
        val savedMode = prefs.getString(KEY_TAILSCALE_MODE, null)
        val mode = TailscaleMode.entries.firstOrNull { it.name == savedMode } ?: TailscaleMode.BuiltIn
        return TailscaleSettings(
            mode = mode,
            enabled = prefs.getBoolean(KEY_TAILSCALE_ENABLED, false),
            hostname = prefs.getString(KEY_TAILSCALE_HOSTNAME, "").orEmpty(),
            controlUrl = prefs.getString(KEY_TAILSCALE_CONTROL_URL, "").orEmpty(),
            backend = TailnetBackend.fromStorage(prefs.getString(KEY_TAILNET_BACKEND, null)),
            managementUrl = prefs.getString(KEY_NETBIRD_MANAGEMENT_URL, "").orEmpty(),
        )
    }

    fun setTailscale(settings: TailscaleSettings) {
        prefs.edit()
            .putString(KEY_TAILSCALE_MODE, settings.mode.name)
            .putBoolean(KEY_TAILSCALE_ENABLED, settings.enabled)
            .putString(KEY_TAILSCALE_HOSTNAME, settings.hostname.trim())
            .putString(KEY_TAILSCALE_CONTROL_URL, settings.controlUrl)
            .putString(KEY_TAILNET_BACKEND, settings.backend.storageKey)
            .putString(KEY_NETBIRD_MANAGEMENT_URL, settings.managementUrl.trim())
            .apply()
    }

    /** Whether the app watches the open host in the background and alerts when a program needs you. */
    fun alerts(): Boolean = prefs.getBoolean(KEY_ALERTS, false)

    fun setAlerts(on: Boolean) {
        prefs.edit().putBoolean(KEY_ALERTS, on).apply()
    }

    /** Whether background alerts also fire when a working pane finishes and enters done or idle. */
    fun alertOnFinished(): Boolean = prefs.getBoolean(KEY_ALERT_ON_FINISHED, false)

    fun setAlertOnFinished(on: Boolean) {
        prefs.edit().putBoolean(KEY_ALERT_ON_FINISHED, on).apply()
    }

    /** Which kinds of alert are on; see [AlertPrefs] for the defaults. */
    fun alertPrefs(): AlertPrefs {
        val d = AlertPrefs()
        return AlertPrefs(
            waiting = prefs.getBoolean(KEY_ALERT_WAITING, d.waiting),
            failed = prefs.getBoolean(KEY_ALERT_FAILED, d.failed),
            done = prefs.getBoolean(KEY_ALERT_DONE, d.done),
            messages = prefs.getBoolean(KEY_ALERT_MESSAGES, d.messages),
            bells = prefs.getBoolean(KEY_ALERT_BELLS, d.bells),
            vibrate = prefs.getBoolean(KEY_ALERT_VIBRATE, d.vibrate),
            progress = prefs.getBoolean(KEY_ALERT_PROGRESS, d.progress),
        )
    }

    fun setAlertPrefs(p: AlertPrefs) {
        prefs.edit()
            .putBoolean(KEY_ALERT_WAITING, p.waiting)
            .putBoolean(KEY_ALERT_FAILED, p.failed)
            .putBoolean(KEY_ALERT_DONE, p.done)
            .putBoolean(KEY_ALERT_MESSAGES, p.messages)
            .putBoolean(KEY_ALERT_BELLS, p.bells)
            .putBoolean(KEY_ALERT_VIBRATE, p.vibrate)
            .putBoolean(KEY_ALERT_PROGRESS, p.progress)
            .apply()
    }

    fun designMode(): DesignMode {
        val saved = prefs.getString(KEY_DESIGN_MODE, null)
        return DesignMode.entries.firstOrNull { it.name == saved } ?: DesignMode.System
    }

    fun setDesignMode(mode: DesignMode) {
        prefs.edit().putString(KEY_DESIGN_MODE, mode.name).apply()
    }

    fun textSize(): TextSize {
        val saved = prefs.getString(KEY_TEXT_SIZE, null)
        return TextSize.entries.firstOrNull { it.name == saved } ?: TextSize.System
    }

    fun setTextSize(size: TextSize) {
        prefs.edit().putString(KEY_TEXT_SIZE, size.name).apply()
    }

    fun terminalThemePreset(): TerminalThemePreset {
        val saved = prefs.getString(KEY_THEME_PRESET, null)
        return TerminalThemePreset.entries.firstOrNull { it.name == saved } ?: TerminalThemePreset.Auto
    }

    fun setTerminalThemePreset(preset: TerminalThemePreset) {
        prefs.edit().putString(KEY_THEME_PRESET, preset.name).apply()
    }

    /** The pane's colours apart from the app's: the app's own until set. */
    fun terminalColors(): TerminalColors = TerminalColors.fromPref(prefs.getString(KEY_TERMINAL_COLORS, null))

    fun setTerminalColors(colors: TerminalColors) {
        prefs.edit().putString(KEY_TERMINAL_COLORS, colors.pref).apply()
    }

    /** When the key bar is drawn; always, unless the person chose otherwise. */
    fun keyBarMode(): KeyBarMode = KeyBarMode.fromStored(prefs.getString(KEY_KEY_BAR_MODE, null))

    /**
     * The mode, and the switch before it as near as it goes (on for [KeyBarMode.Always]) for an
     * older build to read. What a desk keyboard does is read from that switch until it is stored,
     * so it is stored first, as it is now.
     */
    fun setKeyBarMode(mode: KeyBarMode) {
        val deskHides = keyBarDeskHides()
        prefs.edit()
            .putString(KEY_KEY_BAR_MODE, mode.pref)
            .putBoolean(KEY_KEY_BAR_DESK_HIDES, deskHides)
            .putBoolean(KEY_KEY_BAR, mode == KeyBarMode.Always)
            .apply()
    }

    /**
     * Whether a keyboard on the desk hides the key bar. With nothing stored yet it comes from the
     * switch that came before it, as [KeyBarMode.deskHidesFromStored] reads it: on unless that
     * switch kept the bar.
     */
    fun keyBarDeskHides(): Boolean = KeyBarMode.deskHidesFromStored(
        if (prefs.contains(KEY_KEY_BAR_DESK_HIDES)) prefs.getBoolean(KEY_KEY_BAR_DESK_HIDES, true) else null,
        if (prefs.contains(KEY_KEY_BAR)) prefs.getBoolean(KEY_KEY_BAR, false) else null,
    )

    fun setKeyBarDeskHides(on: Boolean) {
        prefs.edit().putBoolean(KEY_KEY_BAR_DESK_HIDES, on).apply()
    }

    /**
     * Settings › General › Reopen the last tab on launch. On by default: a launch goes back to the
     * terminal that was on screen when the app went away. Off, a launch opens the home, and the
     * terminal comes back only after Android itself closed the app. The old release's key.
     */
    fun reopenLastTab(): Boolean = prefs.getBoolean(KEY_REOPEN_LAST_TAB, true)

    fun setReopenLastTab(on: Boolean) {
        prefs.edit().putBoolean(KEY_REOPEN_LAST_TAB, on).apply()
    }

    /** Settings › Security: the app lock, how long away before it asks, and the screenshot block; all off at first. */
    fun security(): SecurityPrefs = SecurityPrefs(
        lock = prefs.getBoolean(KEY_APP_LOCK, false),
        lockAfterSeconds = SecurityPrefs.cleanLockAfter(prefs.getInt(KEY_APP_LOCK_AFTER, SecurityPrefs().lockAfterSeconds)),
        blockScreenshots = prefs.getBoolean(KEY_BLOCK_SCREENSHOTS, false),
    )

    fun setSecurity(security: SecurityPrefs) {
        prefs.edit()
            .putBoolean(KEY_APP_LOCK, security.lock)
            .putInt(KEY_APP_LOCK_AFTER, SecurityPrefs.cleanLockAfter(security.lockAfterSeconds))
            .putBoolean(KEY_BLOCK_SCREENSHOTS, security.blockScreenshots)
            .apply()
    }

    fun voiceTyping(): Boolean = prefs.getBoolean(KEY_VOICE_TYPING, false)

    fun setVoiceTyping(on: Boolean) {
        prefs.edit().putBoolean(KEY_VOICE_TYPING, on).apply()
    }

    /** Off until the person turns it on: a composing keyboard holds each word back until it is done. */
    fun autocorrect(): Boolean = prefs.getBoolean(KEY_AUTOCORRECT, false)

    fun setAutocorrect(on: Boolean) {
        prefs.edit().putBoolean(KEY_AUTOCORRECT, on).apply()
    }

    /** The terminal screen's choices, each at its default (see [ScreenPrefs]) until the person makes it. */
    fun screenPrefs(): ScreenPrefs = ScreenPrefs(
        topBarHide = TopBarHide.fromStored(prefs.getString(KEY_TOP_BAR_HIDE, null)),
        keyByKey = prefs.getBoolean(KEY_FULL_SCREEN_KEY_BY_KEY, true),
        resize = prefs.getBoolean(KEY_FULL_SCREEN_RESIZE, true),
        paneEdge = PaneEdge.fromStored(prefs.getString(KEY_PANE_EDGE, null)),
        keyBarInFullScreen = prefs.getBoolean(KEY_KEY_BAR_IN_FULL_SCREEN, false),
        rotation = Rotation.fromStored(prefs.getString(KEY_ROTATION, null)),
    )

    /** Stores only what differs from what is stored, so a choice left alone keeps following its default. */
    fun setScreenPrefs(screen: ScreenPrefs) {
        val was = screenPrefs()
        val edit = prefs.edit()
        if (screen.topBarHide != was.topBarHide) edit.putString(KEY_TOP_BAR_HIDE, screen.topBarHide.pref)
        if (screen.keyByKey != was.keyByKey) edit.putBoolean(KEY_FULL_SCREEN_KEY_BY_KEY, screen.keyByKey)
        if (screen.resize != was.resize) edit.putBoolean(KEY_FULL_SCREEN_RESIZE, screen.resize)
        if (screen.paneEdge != was.paneEdge) edit.putString(KEY_PANE_EDGE, screen.paneEdge.pref)
        if (screen.keyBarInFullScreen != was.keyBarInFullScreen) edit.putBoolean(KEY_KEY_BAR_IN_FULL_SCREEN, screen.keyBarInFullScreen)
        if (screen.rotation != was.rotation) edit.putString(KEY_ROTATION, screen.rotation.pref)
        edit.apply()
    }

    /**
     * The key bar's keys and its key groups. The first read after an upgrade builds them from what
     * came before - the one order, or the Shift, Alt and C-c switches - and stores them, so the bar
     * stays as it was. Each pill has its own list; the one order is kept beside them for an older
     * build to read, with the order the pills were written with, so an order an older build wrote
     * since (after a downgrade) is read in place of pills it never knew about.
     */
    fun keyArrangement(): KeyArrangement {
        val order = prefs.getString(KEY_KEY_BAR_ORDER, null)
        val hidden = prefs.getString(KEY_KEY_BAR_HIDDEN, null)
        val groups = prefs.getString(KEY_KEY_BAR_GROUPS, null)
        val pills = order != null && order == prefs.getString(KEY_KEY_BAR_PILLS_OF, null)
        fun pill(key: String) = if (pills) prefs.getString(key, null) else null
        val left = pill(KEY_KEY_BAR_LEFT)
        val keys = pill(KEY_KEY_BAR_KEYS)
        val rest = pill(KEY_KEY_BAR_REST)
        val arrangement = KeyArrangement.fromStored(
            order = order,
            hidden = hidden,
            groups = groups,
            groupKeys = { id -> prefs.getString(groupKeysPref(id), null) },
            groupName = { id -> prefs.getString(groupNamePref(id), null) },
            legacyShift = prefs.getBoolean(KEY_KEY_BAR_SHIFT, false),
            legacyAlt = prefs.getBoolean(KEY_KEY_BAR_ALT, false),
            legacyCtrlCHidden = prefs.getString(KEY_KEY_BAR_CTRL_C, null) == CtrlCKey.Hidden.pref,
            left = left,
            keys = keys,
            rest = rest,
        )
        if (hidden == null || groups == null || left == null || keys == null || rest == null) setKeyArrangement(arrangement)
        return arrangement
    }

    fun setKeyArrangement(arrangement: KeyArrangement) {
        val before = prefs.getString(KEY_KEY_BAR_GROUPS, null)?.split(',').orEmpty()
        val order = arrangement.storedOrder()
        val edit = prefs.edit()
            .putString(KEY_KEY_BAR_LEFT, arrangement.storedPill(Pill.Left))
            .putString(KEY_KEY_BAR_KEYS, arrangement.storedPill(Pill.Keys))
            .putString(KEY_KEY_BAR_REST, arrangement.storedPill(Pill.Rest))
            .putString(KEY_KEY_BAR_ORDER, order)
            .putString(KEY_KEY_BAR_PILLS_OF, order)
            .putString(KEY_KEY_BAR_HIDDEN, arrangement.storedHidden())
            .putString(KEY_KEY_BAR_GROUPS, arrangement.storedGroups())
        for (group in arrangement.groups) {
            edit.putString(groupKeysPref(group.id), arrangement.storedGroupKeys(group.id))
            edit.putString(groupNamePref(group.id), group.name)
        }
        // A group deleted leaves nothing behind, so one made again with its id starts afresh.
        for (id in before.map { it.trim() }.filter { id -> BarKey.validGroupId(id) && arrangement.group(id) == null }) {
            edit.remove(groupKeysPref(id)).remove(groupNamePref(id))
        }
        edit.apply()
    }

    private fun groupKeysPref(id: String) = "keybar_group_$id"
    private fun groupNamePref(id: String) = "keybar_group_${id}_name"

    /**
     * How the C-c key behaves; a tap sends it unless the person chose otherwise. Whether it shows
     * at all is the key arrangement's now: a "hidden" stored before that reads as a tap.
     */
    fun keyBarCtrlC(): CtrlCKey = CtrlCKey.fromPref(prefs.getString(KEY_KEY_BAR_CTRL_C, null))
        .let { if (it == CtrlCKey.Hidden) CtrlCKey.Tap else it }

    fun setKeyBarCtrlC(choice: CtrlCKey) {
        prefs.edit().putString(KEY_KEY_BAR_CTRL_C, choice.pref).apply()
    }

    /**
     * What a tap, a double tap and a long press on the terminal do, and their times. The double tap
     * was a switch for full screen, and the keyboard's a switch of its own, before they had choices;
     * those switches decide them until one is made, and are left in place for an older build to read.
     */
    fun gestures(): GestureSettings = GestureSettings.fromStored(
        tap = prefs.getString(KEY_GESTURE_TAP, null),
        doubleTap = prefs.getString(KEY_GESTURE_DOUBLE_TAP, null),
        longPress = prefs.getString(KEY_GESTURE_LONG_PRESS, null),
        waitForDoubleTap = prefs.getBoolean(KEY_GESTURE_WAIT, false),
        doubleTapMs = prefs.getInt(KEY_GESTURE_DOUBLE_TAP_MS, 0),
        longPressMs = prefs.getInt(KEY_GESTURE_LONG_PRESS_MS, 0),
        legacyDoubleTapFullScreen = if (prefs.contains(KEY_DOUBLE_TAP_FULL_SCREEN)) prefs.getBoolean(KEY_DOUBLE_TAP_FULL_SCREEN, true) else null,
        legacyKeyboardDoubleTap = if (prefs.contains(KEY_KEYBOARD_DOUBLE_TAP)) prefs.getBoolean(KEY_KEYBOARD_DOUBLE_TAP, false) else null,
    )

    fun setGestures(gestures: GestureSettings) {
        prefs.edit()
            .putString(KEY_GESTURE_TAP, gestures.tap.pref)
            .putString(KEY_GESTURE_DOUBLE_TAP, gestures.doubleTap.pref)
            .putString(KEY_GESTURE_LONG_PRESS, gestures.longPress.pref)
            .putBoolean(KEY_GESTURE_WAIT, gestures.waitForDoubleTap)
            .putInt(KEY_GESTURE_DOUBLE_TAP_MS, gestures.doubleTapMs)
            .putInt(KEY_GESTURE_LONG_PRESS_MS, gestures.longPressMs)
            .apply()
    }

    fun resizeTerminalOnKeyboard(hostId: String, sessionId: String, paneId: String): Boolean =
        paneId in decodeResizePanes(prefs.getString(resizePanesKey(hostId), null))[sessionId].orEmpty()

    fun setResizeTerminalOnKeyboard(hostId: String, sessionId: String, paneId: String, enabled: Boolean) {
        val updated = updateResizePanes(prefs.getString(resizePanesKey(hostId), null), sessionId, paneId, enabled)
        prefs.edit().apply {
            if (updated == null) remove(resizePanesKey(hostId)) else putString(resizePanesKey(hostId), updated)
        }.apply()
    }

    /** The terminal's text size for new tabs, as a share of 12 sp. */
    fun fontScale(): Float = prefs.getFloat(KEY_FONT, TextScale.DEFAULT)

    fun terminalFont(): String = prefs.getString("terminal_font", null)
        ?: if (prefs.getBoolean("downloaded_font", false)) "jetbrains-mono" else SYSTEM_FONT

    fun setTerminalFont(id: String) {
        prefs.edit().putString("terminal_font", id).apply()
    }

    fun setFontScale(scale: Float) {
        prefs.edit().putFloat(KEY_FONT, TextScale.clamp(scale)).apply()
    }

    fun clipboardReadPolicy(): ClipboardReadPolicy {
        val saved = prefs.getString(KEY_CLIPBOARD_READ, null)
        return ClipboardReadPolicy.entries.firstOrNull { it.name == saved } ?: ClipboardReadPolicy.Ask
    }

    fun setClipboardReadPolicy(policy: ClipboardReadPolicy) {
        prefs.edit().putString(KEY_CLIPBOARD_READ, policy.name).apply()
    }

    private fun write(hosts: List<SavedHost>) {
        val arr = JSONArray()
        hosts.forEach { h ->
            arr.put(
                JSONObject()
                    .put("id", h.id)
                    .put("label", h.label)
                    .put("host", h.host)
                    .put("port", h.port)
                    .put("plaintext", h.plaintext)
                    .put("viaTailscale", h.viaTailscale)
                    .put("tailnetProfile", h.tailnetProfile)
                    .put("sshUser", h.sshUser)
                    .put("sshPassword", sealed(h.sshPassword, h.stored?.password))
                    .put("sshPrivateKey", sealed(h.sshPrivateKey, h.stored?.privateKey))
                    .put("sshPassphrase", sealed(h.sshPassphrase, h.stored?.passphrase))
                    .put("sshHostKey", h.sshHostKey)
                    .apply { if (h.fallbacks.isNotEmpty()) put("fallbacks", JSONArray(h.fallbacks)) }
                    .apply { if (!h.tryOthers) put("tryOthers", false) },
            )
        }
        prefs.edit().putString(KEY_HOSTS, arr.toString()).apply()
    }

    /**
     * What to write for a secret now [value], read as [was]: the text that was read when the value
     * is what it opened to - or still empty, not opened or not openable - and only a changed
     * secret sealed again. So a keystore that cannot open a secret never writes it over.
     */
    private fun sealed(value: String, was: Sealed?): String =
        if (was != null && value == (was.opened ?: "")) was.text else secrets.seal(value)

    companion object {
        private const val KEY_HOSTS = "hosts"
        private const val KEY_LAST_HOST = "last_host"
        internal const val KEY_CONNECTED_HOSTS = "connected_hosts"
        private const val KEY_IMPORT_KEY_HOSTS = "import_key_hosts"

        /** What is kept of a key to recognise it later: a SHA-256, so the record holds nothing to sign in with. */
        fun keyDigest(privateKey: String): String =
            java.security.MessageDigest.getInstance("SHA-256").digest(privateKey.toByteArray()).joinToString("") { "%02x".format(it) }
        private const val KEY_MONITORING_DISABLED = "monitoring_disabled"
        private const val KEY_TERMINAL_OPEN = "terminal_open"
        private const val KEY_FONT = "font_scale"
        private const val KEY_ALERTS = "background_alerts"
        private const val KEY_ALERT_ON_FINISHED = "background_alerts_on_finished"
        private const val KEY_ALERT_WAITING = "alerts.waiting"
        private const val KEY_ALERT_FAILED = "alerts.failed"
        private const val KEY_ALERT_DONE = "alerts.done"
        private const val KEY_ALERT_MESSAGES = "alerts.messages"
        private const val KEY_ALERT_BELLS = "alerts.bells"
        private const val KEY_ALERT_VIBRATE = "alerts.vibrate"
        private const val KEY_ALERT_PROGRESS = "alerts.progress"
        private const val KEY_DESIGN_MODE = "design_mode"
        private const val KEY_TEXT_SIZE = "text_size"
        private const val KEY_THEME_PRESET = "terminal_theme_preset"
        private const val KEY_TERMINAL_COLORS = "terminal_colors"
        private const val KEY_KEY_BAR = "key_bar_always"
        private const val KEY_KEY_BAR_MODE = "key_bar_mode"
        private const val KEY_KEY_BAR_DESK_HIDES = "key_bar_desk_hides"
        private const val KEY_REOPEN_LAST_TAB = "reopen_last_tab"
        private const val KEY_APP_LOCK = "app_lock"
        private const val KEY_APP_LOCK_AFTER = "app_lock_after"
        private const val KEY_BLOCK_SCREENSHOTS = "block_screenshots"
        private const val KEY_VOICE_TYPING = "voice_typing"
        private const val KEY_AUTOCORRECT = "autocorrect"
        private const val KEY_FULL_SCREEN_KEY_BY_KEY = "full_screen_key_by_key"
        private const val KEY_FULL_SCREEN_RESIZE = "full_screen_resize"
        private const val KEY_TOP_BAR_HIDE = "top_bar_hide"
        private const val KEY_PANE_EDGE = "pane_edge"
        private const val KEY_KEY_BAR_IN_FULL_SCREEN = "key_bar_in_full_screen"
        private const val KEY_ROTATION = "rotation"
        private const val KEY_KEY_BAR_SHIFT = "keybar_shift"
        private const val KEY_KEY_BAR_ALT = "keybar_alt"
        private const val KEY_KEY_BAR_CTRL_C = "keybar_ctrl_c"
        private const val KEY_KEY_BAR_ORDER = "keybar_order"
        private const val KEY_KEY_BAR_HIDDEN = "keybar_hidden"
        private const val KEY_KEY_BAR_LEFT = "keybar_left"
        private const val KEY_KEY_BAR_KEYS = "keybar_keys"
        private const val KEY_KEY_BAR_REST = "keybar_rest"
        private const val KEY_KEY_BAR_PILLS_OF = "keybar_pills_of"
        private const val KEY_KEY_BAR_GROUPS = "keybar_groups"
        private const val KEY_KEYBOARD_DOUBLE_TAP = "keyboard_double_tap"
        private const val KEY_DOUBLE_TAP_FULL_SCREEN = "double_tap_full_screen"
        private const val KEY_GESTURE_TAP = "gesture_tap"
        private const val KEY_GESTURE_DOUBLE_TAP = "gesture_double_tap"
        private const val KEY_GESTURE_LONG_PRESS = "gesture_long_press"
        private const val KEY_GESTURE_WAIT = "gesture_wait_double_tap"
        private const val KEY_GESTURE_DOUBLE_TAP_MS = "gesture_double_tap_ms"
        private const val KEY_GESTURE_LONG_PRESS_MS = "gesture_long_press_ms"
        private const val KEY_TAILSCALE_MODE = "tailscale_mode"
        private const val KEY_TAILSCALE_ENABLED = "tailscale_enabled"
        private const val KEY_TAILSCALE_HOSTNAME = "tailscale_hostname"
        private const val KEY_TAILSCALE_CONTROL_URL = "tailscale_control_url"
        private const val KEY_TAILNET_BACKEND = "tailnet_backend"
        private const val KEY_NETBIRD_MANAGEMENT_URL = "netbird_management_url"
        private const val KEY_CLIPBOARD_READ = "clipboard_read_policy"
        fun newId(): String = UUID.randomUUID().toString()
        private fun lastKey(id: String) = "last:$id"
        private fun panesKey(id: String) = "panes:$id"
        private fun sessionsKey(id: String) = "sessions:$id"
        private fun resizePanesKey(id: String) = "resize_panes:$id"
        private fun routeKey(id: String) = "route:$id"
    }
}

/**
 * The hosts to connect from a stored list ([raw]), in order. Where none is stored, every host in
 * [saved] but those in [disabled], which a Disconnect used to opt out one by one.
 */
internal fun connectedHostsFrom(raw: String?, disabled: Set<String>, saved: Collection<String>): List<String> =
    decodeConnectedHosts(raw) ?: saved.filter { it !in disabled }

/** The ids of a stored list of connected hosts, or null where none is stored (or it cannot be read). */
internal fun decodeConnectedHosts(raw: String?): List<String>? {
    val arr = raw?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return null
    return List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }.distinct()
}

internal fun encodeConnectedHosts(ids: List<String>): String = JSONArray(ids.distinct()).toString()

internal fun decodeResizePanes(raw: String?): Map<String, Set<String>> {
    if (raw.isNullOrBlank()) return emptyMap()
    val root = JSONObject(raw)
    return buildMap {
        root.keys().forEach { sessionId ->
            val arr = root.optJSONArray(sessionId) ?: return@forEach
            val panes = buildSet {
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
            if (panes.isNotEmpty()) put(sessionId, panes)
        }
    }
}

private fun encodeResizePanes(panesBySession: Map<String, Set<String>>): String? {
    if (panesBySession.isEmpty()) return null
    val root = JSONObject()
    panesBySession.forEach { (sessionId, panes) ->
        if (panes.isNotEmpty()) root.put(sessionId, JSONArray(panes.toList()))
    }
    return if (root.length() == 0) null else root.toString()
}

internal fun updateResizePanes(raw: String?, sessionId: String, paneId: String, enabled: Boolean): String? {
    val current = decodeResizePanes(raw).mapValues { it.value.toMutableSet() }.toMutableMap()
    if (enabled) {
        current.getOrPut(sessionId) { mutableSetOf() }.add(paneId)
    } else {
        val panes = current[sessionId]
        if (panes != null) {
            panes.remove(paneId)
            if (panes.isEmpty()) current.remove(sessionId)
        }
    }
    return encodeResizePanes(current)
}

internal fun pruneResizePanes(
    raw: String?,
    aliveSessions: Collection<String>,
    keepSessionId: String? = null,
): String? {
    val current = decodeResizePanes(raw)
    if (current.isEmpty()) return null
    val alive = aliveSessions.toSet()
    val kept = current.filterKeys { it in alive || it == keepSessionId }
    return encodeResizePanes(kept)
}
