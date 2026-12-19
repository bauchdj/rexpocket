package me.leaver.rexpocket.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import me.leaver.rexpocket.core.TailnetPath
import me.leaver.rexpocket.net.TailnetConfig
import me.leaver.rexpocket.net.TailnetException
import me.leaver.rexpocket.net.TailnetNode
import me.leaver.rexpocket.net.TailscaleStatus
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * A node for the tailnet control's tests: its state is the test's to set, a start leaves it as
 * [afterStart] says, and starts and stops are counted.
 */
internal class FakeTailnetNode(
    var afterStart: TailscaleStatus = TailscaleStatus(backendState = "Running"),
    override val watched: Boolean = false,
) : TailnetNode {
    val state = MutableStateFlow(TailscaleStatus())
    override val status: StateFlow<TailscaleStatus> = state
    override val proxyPort: Int = 1080
    val starts = AtomicInteger()
    val stops = AtomicInteger()

    /** What a start fails with, when set. */
    @Volatile var startError: String? = null

    /** How long a start takes. */
    @Volatile var startMillis = 0L

    override fun knows(host: String) = true
    override suspend fun awaitPeer(host: String, timeoutMs: Long) = true
    override fun probePath(host: String): TailnetPath = TailnetPath.Unreachable("test")
    override fun dialError(host: String): String? = null
    override fun resetNetwork(reason: String) = Unit
    override fun leave() = Unit
    override fun returned() = Unit

    override fun start(config: TailnetConfig): Int {
        starts.incrementAndGet()
        if (startMillis > 0) Thread.sleep(startMillis)
        startError?.let { throw TailnetException(it) }
        state.value = afterStart
        return proxyPort
    }

    override fun stop() {
        stops.incrementAndGet()
        state.value = TailscaleStatus()
    }

    override fun stopAsync() = stop()

    /** The accounts whose logins were forgotten, in order. */
    val forgotten = CopyOnWriteArrayList<String>()

    override fun forgetProfile(profile: String) {
        forgotten += profile
    }
}
