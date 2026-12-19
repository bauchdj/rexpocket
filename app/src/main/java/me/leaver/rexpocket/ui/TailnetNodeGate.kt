package me.leaver.rexpocket.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serializes the changes to the tailnet node, which lives as long as the process: the node stops
 * only after the connections that went through it are gone, and anything that wants it meanwhile
 * waits for that. The wait happens before the lock is taken, never while holding it: the stop needs
 * the lock itself, so a waiter holding it would wait for the stop that waits for the lock.
 *
 * Used from the main thread.
 */
internal class TailnetNodeGate(private val teardownScope: CoroutineScope) {
    private val mutex = Mutex()

    /** The stop in progress, if any. A later one joins it: the screen may close and open again meanwhile. */
    private var closing: Job? = null

    /** Stops the node through [stop], once [pending] and the close before this one are done. */
    fun close(pending: List<Job>, stop: suspend () -> Unit) {
        val predecessor = closing
        closing = teardownScope.launch {
            predecessor?.join()
            pending.forEach { it.join() }
            mutex.withLock { stop() }
        }
    }

    /** Returns once the close in progress, if any, has stopped the node. */
    suspend fun awaitClosed() {
        closing?.join()
    }

    /** Runs [block] with the node to itself, after the close in progress. */
    suspend fun <T> withNode(block: suspend () -> T): T {
        awaitClosed()
        return mutex.withLock { block() }
    }
}
