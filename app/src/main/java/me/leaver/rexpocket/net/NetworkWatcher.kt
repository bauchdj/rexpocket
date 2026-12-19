package me.leaver.rexpocket.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import me.leaver.rexpocket.diagnostics.Diagnostics

/**
 * Calls [onChange] when the phone's default network becomes a different one: Wi-Fi to mobile data,
 * or back after a gap. A socket on the network that went away can take a minute of pings to notice,
 * so the connection is better redialed at once. The network the phone has when [start] runs is not
 * a change; one that comes after a start with none is, so hosts that failed offline dial at once.
 *
 * A move from one network straight to another (Wi-Fi handing over to mobile data, and often back a
 * moment later) is told [DEBOUNCE_MS] after the last move, and only when the network then differs
 * from the one the hosts were last told of: a flap is one redial or none, not two. A network that
 * comes after none is told at once, as nothing that was up can still be saved.
 */
class NetworkWatcher(context: Context, private val onChange: () -> Unit) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    // Set on the main thread by start and stop, read and moved on the system's network thread.
    @Volatile private var current: Network? = null

    /** The network [onChange] was last told of, or the one there at the start. */
    @Volatile private var settled: Network? = null

    private val handler = Handler(Looper.getMainLooper())
    private val settle = Runnable {
        val now = current
        if (now != null && now != settled) {
            settled = now
            Diagnostics.event(TAG, "network changed")
            onChange()
        }
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val previous = current
            current = network
            Diagnostics.event(TAG, "network available (was ${previous != null})")
            if (previous != network) {
                handler.removeCallbacks(settle)
                if (previous == null) {
                    settled = network
                    onChange()
                } else {
                    handler.postDelayed(settle, DEBOUNCE_MS)
                }
            }
        }

        override fun onLost(network: Network) {
            if (current == network) current = null
            Diagnostics.event(TAG, "network lost")
        }
    }

    fun start() {
        // The callback's first call names the network there now, which is no change. Taking the
        // first call for that instead missed the one that mattered: with no network at the start,
        // the first is the network coming, and hosts that failed offline waited out their backoff.
        current = runCatching { connectivity?.activeNetwork }.getOrNull()
        settled = current
        runCatching { connectivity?.registerDefaultNetworkCallback(callback) }
    }

    fun stop() {
        runCatching { connectivity?.unregisterNetworkCallback(callback) }
        handler.removeCallbacks(settle)
        current = null
        settled = null
    }

    companion object {
        private const val TAG = "RexPocketNet"

        /** How long a move between two networks has to hold before the hosts redial. */
        const val DEBOUNCE_MS = 2_000L
    }
}
