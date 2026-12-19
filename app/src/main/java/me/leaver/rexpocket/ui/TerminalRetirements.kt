package me.leaver.rexpocket.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * How each host's terminal is being let go by a screen that is going away. The session stays with
 * the process, so whatever takes a pane of it next waits for this, or the old screen's release of
 * the pane could disown the one the new screen just took.
 *
 * Used from the main thread, with [scope] on it.
 */
internal class TerminalRetirements(private val scope: CoroutineScope) {
    private val pending = mutableMapOf<String, Job>()

    /** [retirement] lets go of a screen's terminal of [hostId]; it joins the ones before it. */
    fun add(hostId: String, retirement: Job) {
        val earlier = pending[hostId]
        val job = scope.launch(start = CoroutineStart.LAZY) {
            earlier?.join()
            retirement.join()
            if (pending[hostId] === coroutineContext[Job]) pending.remove(hostId)
        }
        pending[hostId] = job
        job.start()
    }

    /** The terminals of [hostId] still being let go, or null. */
    operator fun get(hostId: String): Job? = pending[hostId]
}
