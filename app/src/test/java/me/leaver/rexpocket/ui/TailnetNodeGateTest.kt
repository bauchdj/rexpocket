package me.leaver.rexpocket.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class TailnetNodeGateTest {
    /**
     * The screen closes and opens again while the first one's connections are still going. The new
     * one's start must not take the node and then wait for the stop, which needs the node itself.
     */
    @Test
    fun aStartDuringTheCloseWaitsWithoutHoldingTheNode(): Unit = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[Job]))
        try {
            val gate = TailnetNodeGate(scope)
            val events = CopyOnWriteArrayList<String>()
            val teardown = Job()
            gate.close(listOf(teardown)) { events += "stop" }
            val start = scope.launch { gate.withNode { events += "start" } }
            yield()
            assertFalse(start.isCompleted)

            teardown.complete()
            withTimeout(5_000) { start.join() }
            assertEquals(listOf("stop", "start"), events)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aCloseWaitsForTheCloseBeforeIt(): Unit = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[Job]))
        try {
            val gate = TailnetNodeGate(scope)
            val events = CopyOnWriteArrayList<String>()
            val first = Job()
            gate.close(listOf(first)) { events += "first" }
            gate.close(emptyList()) { events += "second" }
            yield()
            assertEquals(emptyList<String>(), events)

            first.complete()
            withTimeout(5_000) { gate.awaitClosed() }
            assertEquals(listOf("first", "second"), events)
        } finally {
            scope.cancel()
        }
    }
}
