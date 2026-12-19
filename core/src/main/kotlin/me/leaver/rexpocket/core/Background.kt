package me.leaver.rexpocket.core

// Background mode: which hosts stay connected while the app is away, and which connect on their own.

/**
 * What a host does while the app is away.
 * - [Follow], the default: it stays connected if it was connected.
 * - [Always]: it connects at every launch and every restart, even after a Disconnect, and stays.
 * - [Off]: it is let go a while after the app leaves the screen, and comes back with the screen.
 */
enum class BackgroundKeep { Follow, Always, Off }

/**
 * What one host does in the background. [stay]: it stays connected while the app is away (and
 * after the task is swiped away or Android restarted the app), so its programs can alert; off, it
 * is let go a while after the app leaves the screen and comes back with it. [always]: it connects
 * at every launch and every restart, even after a Disconnect, and stays (it implies [stay]).
 * [muted] are the tabs (Rex's window ids) the person muted ("Mute this tab", or Mute on an alert):
 * none of their panes alerts.
 */
data class HostBackground(
    val stay: Boolean = true,
    val always: Boolean = false,
    val muted: Set<String> = emptySet(),
) {
    /** Whether the panes of tab [windowId] stay quiet. */
    fun mutes(windowId: String?): Boolean = windowId != null && windowId in muted

    /** Tab [windowId] muted or not; the oldest mutes go past [MAX_MUTED]. */
    fun withMuted(windowId: String, on: Boolean): HostBackground =
        copy(muted = if (on) (muted - windowId + windowId).toList().takeLast(MAX_MUTED).toSet() else muted - windowId)

    /**
     * Whether [move] is an alert for a pane of a muted tab, found among the panes of [views]. A
     * cancel is never silenced: what a mute finds up goes.
     */
    fun silences(move: AlertMove, views: Collection<SessionView>): Boolean {
        if (move !is AlertMove.Post || muted.isEmpty()) return false
        val tab = views.firstNotNullOfOrNull { v -> v.windows.firstOrNull { w -> w.blocks.any { it.id == move.block } } }
        return mutes(tab?.id)
    }

    /** Whether this host is kept connected while the app is away. */
    val kept: Boolean get() = stay || always

    /** These choices as the one choice the settings page shows. */
    val keep: BackgroundKeep
        get() = when {
            always -> BackgroundKeep.Always
            stay -> BackgroundKeep.Follow
            else -> BackgroundKeep.Off
        }

    /** These choices with [keep] as the background choice. */
    fun withKeep(keep: BackgroundKeep): HostBackground = when (keep) {
        BackgroundKeep.Always -> copy(stay = true, always = true)
        BackgroundKeep.Follow -> copy(stay = true, always = false)
        BackgroundKeep.Off -> copy(stay = false, always = false)
    }

    val isDefault: Boolean get() = this == HostBackground()

    companion object {
        /** The most tabs one host keeps muted: a closed tab's mute stays, so the oldest go. */
        const val MAX_MUTED = 100
    }
}

/** Every host's [HostBackground], by host id; a host not in it has the defaults. */
data class BackgroundHosts(val hosts: Map<String, HostBackground> = emptyMap()) {
    fun of(hostId: String): HostBackground = hosts[hostId] ?: HostBackground()

    fun with(hostId: String, next: HostBackground): BackgroundHosts =
        BackgroundHosts(if (next.isDefault) hosts - hostId else hosts + (hostId to next))

    /** Only the hosts still in [saved]: a deleted host's choices go with it. */
    fun keep(saved: Collection<String>): BackgroundHosts = BackgroundHosts(hosts.filterKeys { it in saved })

    /**
     * The hosts to connect when the app starts with a screen: the one open last, then the ones
     * connected when it went (never disconnected), then the always-connected, each once and only
     * if still [saved].
     */
    fun atLaunch(last: String?, connected: List<String>, saved: List<String>): List<String> =
        (listOfNotNull(last) + connected + saved.filter { of(it).always }).distinct().filter { it in saved }

    /**
     * The hosts to connect when Android starts the app without a screen - the watch restarted
     * after its process was killed, after a reboot or an update: the connected ones that stay in
     * the background, and the always-connected. With background mode off, none.
     */
    fun inBackground(on: Boolean, connected: List<String>, saved: List<String>): List<String> {
        if (!on) return emptyList()
        return (connected.filter { of(it).kept } + saved.filter { of(it).always }).distinct().filter { it in saved }
    }

    /**
     * The connected hosts to let go while the app is away: those not kept in the background,
     * except [onScreen], the host of the terminal the person left, which comes back as it was.
     */
    fun toPark(connected: Collection<String>, onScreen: String?): List<String> =
        connected.filter { !of(it).kept && it != onScreen }
}
