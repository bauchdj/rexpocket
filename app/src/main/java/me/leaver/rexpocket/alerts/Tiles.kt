package me.leaver.rexpocket.alerts

import android.annotation.SuppressLint
import android.app.Application
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import me.leaver.rexpocket.MainActivity
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.data.HostStore
import me.leaver.rexpocket.diagnostics.Diagnostics
import me.leaver.rexpocket.ui.Connections

// Quick Settings tiles for hosts: a tap connects or disconnects, the subtitle says the state, a long
// press opens Settings › Background and notifications, where the tiles are listed. Android declares
// tile services in the manifest, so the app cannot add one per host; it has a pool of three, each
// bound to a host the person picks (the first tap of an unbound tile, or Add a tile on a host's menu).

/** What a host's tile says it is: the words of a connection, in four states. */
internal enum class TileLink { Off, Connecting, Connected, Failed }

/** A host's tile state from its connection's phase; null is no connection. */
internal fun tileLink(phase: Phase?): TileLink = when (phase) {
    null, Phase.Idle -> TileLink.Off
    Phase.Connecting, Phase.Reconnecting -> TileLink.Connecting
    Phase.Live -> TileLink.Connected
    Phase.Failed -> TileLink.Failed
}

/** What a tap on a tile does in each [TileLink]. */
internal enum class TileTap { Connect, Retry, Disconnect }

internal fun tapOf(link: TileLink): TileTap = when (link) {
    TileLink.Off -> TileTap.Connect
    TileLink.Failed -> TileTap.Retry
    TileLink.Connecting, TileLink.Connected -> TileTap.Disconnect
}

/** The state words, as strings, for the tile. */
internal fun linkWord(link: TileLink): Int = when (link) {
    TileLink.Off -> R.string.conn_state_off
    TileLink.Connecting -> R.string.conn_state_connecting
    TileLink.Connected -> R.string.conn_state_connected
    TileLink.Failed -> R.string.conn_state_failed
}

/** How a tile's host is kept in the preferences: `host:<id>`. */
internal fun tileValue(hostId: String): String = "$HOST_PREFIX$hostId"

/** The host id of a kept binding; null for anything else, a free tile included. */
internal fun tileHost(value: String?): String? =
    value?.takeIf { it.startsWith(HOST_PREFIX) }?.substring(HOST_PREFIX.length)?.takeIf { it.isNotEmpty() }

private const val HOST_PREFIX = "host:"

/** The host id each of the pool's tiles is bound to, by slot (1 to [TileStore.SLOTS]); null is a free tile. */
internal class TileSlots(val hosts: List<String?>) {
    /** The slot [hostId] is on, if any. */
    fun slotOf(hostId: String): Int? = hosts.indexOf(hostId).takeIf { it >= 0 }?.plus(1)

    /** The slot for [hostId]: the one it is on, or the first free one; null when all are taken. */
    fun slotFor(hostId: String): Int? = slotOf(hostId) ?: hosts.indexOf(null).takeIf { it >= 0 }?.plus(1)

    /** The slots with [hostId], or none, on [slot]. A host is on one tile at most: it leaves the one it was on. */
    fun with(slot: Int, hostId: String?): TileSlots = TileSlots(
        hosts.mapIndexed { i, on -> if (i == slot - 1) hostId else on.takeUnless { hostId != null && it == hostId } },
    )
}

/** Which host each of the pool's tiles is bound to, kept in the preferences as `tile.<slot>`. */
class TileStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("rexpocket", Context.MODE_PRIVATE)

    fun of(slot: Int): String? = tileHost(prefs.getString(key(slot), null))

    fun bind(slot: Int, hostId: String?) {
        prefs.edit().apply { if (hostId == null) remove(key(slot)) else putString(key(slot), tileValue(hostId)) }.commit()
        changes.value++
    }

    /** Every slot's host, slot 1 first; null for a free one. */
    internal fun slots(): TileSlots = TileSlots((1..SLOTS).map { of(it) })

    private fun key(slot: Int) = "tile.$slot"

    /**
     * Whether [slot]'s tile is in Quick Settings, as far as the app was told: Android's answer to
     * Add a tile, or the tile itself when it is added or removed. Null when it never said.
     */
    fun added(slot: Int): Boolean? = if (prefs.contains(addedKey(slot))) prefs.getBoolean(addedKey(slot), false) else null

    fun setAdded(slot: Int, added: Boolean) {
        if (added(slot) == added) return
        prefs.edit().putBoolean(addedKey(slot), added).apply()
        changes.value++
    }

    private fun addedKey(slot: Int) = "tile.$slot.added"

    companion object {
        const val SLOTS = 3

        /** Counts every change to a binding, so the pages that show them read them again. */
        val changes = MutableStateFlow(0)

        /**
         * Puts [hostId] on [slot], or frees it when [hostId] is null. A host is on one tile at most:
         * one that was on another tile leaves it. Every tile that changed is told to redraw.
         */
        fun assign(context: Context, slot: Int, hostId: String?) {
            val store = TileStore(context)
            val was = hostId?.let { store.slots().slotOf(it) }?.takeIf { it != slot }
            if (was != null) store.bind(was, null)
            store.bind(slot, hostId)
            Diagnostics.event(TAG, "tile $slot: ${if (hostId == null) "cleared" else "host"}${if (was != null) " (moved from $was)" else ""}")
            refresh(context, slot)
            if (was != null) refresh(context, was)
        }

        /** Frees whichever tile shows [hostId]. */
        fun remove(context: Context, hostId: String) {
            TileStore(context).slots().slotOf(hostId)?.let { assign(context, it, null) }
        }

        /** The picker for [slot], in the app's own activity: Change… on a host's menu and in Settings. */
        fun pickerIntent(context: Context, slot: Int): Intent =
            Intent(context, TilePickerActivity::class.java).putExtra(TilePickerActivity.EXTRA_SLOT, slot)

        fun component(context: Context, slot: Int): ComponentName = ComponentName(context, serviceOf(slot))

        private fun serviceOf(slot: Int): Class<out HostTile> = when (slot) {
            1 -> RexTile1::class.java
            2 -> RexTile2::class.java
            else -> RexTile3::class.java
        }

        /** The slot of a tile's component, as a long press hands it to the page it opens. */
        fun slotOf(component: ComponentName?): Int? =
            (1..SLOTS).firstOrNull { component?.className == serviceOf(it).name }

        /** Tells Android to ask [slot]'s tile for its look again. */
        fun refresh(context: Context, slot: Int) {
            runCatching { TileService.requestListeningState(context, component(context, slot)) }
        }

        /**
         * Binds a free tile to [hostId] and, on Android 13 and later, asks to add it to Quick
         * Settings. Gives the slot, or null when all three are bound to others.
         */
        fun add(context: Context, hostId: String, label: String): Int? {
            val slot = TileStore(context).slots().slotFor(hostId) ?: return null
            assign(context, slot, hostId)
            return requestAdd(context, slot, label)
        }

        /** On Android 13 and later, asks Android to put [slot]'s tile in Quick Settings. */
        @SuppressLint("WrongConstant")
        fun requestAdd(context: Context, slot: Int, label: String): Int {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching {
                    context.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
                        component(context, slot),
                        label,
                        Icon.createWithResource(context, R.drawable.ic_host),
                        context.mainExecutor,
                    ) { result ->
                        Diagnostics.event(TAG, "tile $slot add: $result")
                        // Added now or before: in Quick Settings. Dismissed: bound, but not there.
                        when (result) {
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> TileStore(context).setAdded(slot, true)
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> TileStore(context).setAdded(slot, false)
                            else -> Unit
                        }
                    }
                }
            }
            return slot
        }

        private const val TAG = "RexPocketTile"
    }
}

/** A host's name as a tile and the picker say it, or null when the host is gone. */
internal fun tileName(store: HostStore, hostId: String): String? =
    store.find(hostId)?.let { it.label.ifBlank { it.host } }

/**
 * One tile of the pool. While Quick Settings is open it follows its host's state; a tap connects it
 * when it is off, tries it again when it failed and disconnects it otherwise; an unbound tile, or
 * one whose host is gone, opens the picker.
 */
abstract class HostTile(private val slot: Int) : TileService() {
    private var scope: CoroutineScope? = null

    private val connections: Connections get() = Connections.of(application as Application)

    override fun onTileAdded() {
        super.onTileAdded()
        TileStore(this).setAdded(slot, true)
    }

    override fun onTileRemoved() {
        TileStore(this).setAdded(slot, false)
        super.onTileRemoved()
    }

    override fun onStartListening() {
        super.onStartListening()
        // Listening at all means it is in Quick Settings.
        TileStore(this).setAdded(slot, true)
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope = it }
        s.launch { connections.states.collect { show() } }
        show()
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val c = connections
        val saved = TileStore(this).of(slot)?.let { c.store.find(it) }
        if (saved == null) {
            open(TileStore.pickerIntent(this, slot).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val hostId = saved.id
        val tap = tapOf(tileLink(c[hostId]?.state?.phase))
        Diagnostics.event(TAG, "tile $slot: ${tap.name.lowercase()}")
        when (tap) {
            // Not connected after a failure: tried again now, as the connection's own Retry does.
            TileTap.Retry -> {
                val connection = c[hostId]
                if (connection != null && connection.sessionJob?.isActive == true) {
                    connection.session?.retryNow()
                } else {
                    c.stop(hostId)
                    c.ensureConnected(saved)
                }
                if (Alerts.enabled.value) keepWatching()
            }
            TileTap.Connect -> {
                c.ensureConnected(saved)
                // The connection lives as long as the process: background alerts' watch holds it;
                // without them, the app is opened, which is what holds it then.
                if (Alerts.enabled.value) keepWatching() else open(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            TileTap.Disconnect -> {
                c.disconnect(hostId)
                if (c.keys.isEmpty()) Alerts.unwatch(this)
            }
        }
        show()
    }

    /** Starts the watch as after a restart, which also connects the hosts kept in the background, when it is not up. */
    private fun keepWatching() {
        if (!WatchService.running) Alerts.restore(this)
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun open(intent: Intent) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(PendingIntent.getActivity(this, slot, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }.onFailure {
            // A tile Quick Settings is not bound to (a panel already closing): opened as is.
            Diagnostics.event(TAG, "tile $slot: collapse failed (${it.javaClass.simpleName}); opening directly")
            runCatching { startActivity(intent) }
        }
    }

    private fun show() {
        val tile = qsTile ?: return
        val c = connections
        val bound = TileStore(this).of(slot)
        val name = bound?.let { tileName(c.store, it) }
        val link = if (bound != null && name != null) tileLink(c[bound]?.state?.phase) else null
        tile.label = name ?: getString(R.string.tile_slot_label, slot)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_host)
        tile.state = if (link == null || link == TileLink.Off) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        val subtitle = when {
            bound == null -> getString(R.string.tile_pick)
            name == null -> getString(R.string.tile_gone)
            else -> getString(linkWord(link ?: TileLink.Off))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = subtitle
        tile.contentDescription = "${tile.label}, $subtitle"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tile.stateDescription = subtitle
        tile.updateTile()
    }

    private companion object {
        const val TAG = "RexPocketTile"
    }
}

class RexTile1 : HostTile(1)
class RexTile2 : HostTile(2)
class RexTile3 : HostTile(3)
