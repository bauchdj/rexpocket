package me.leaver.rexpocket.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The size loop waits for news - a new size, or the pane becoming sizeable - instead of looking
 * every 100 ms (250 ms for a pane that may not be sized), and still sends at once on each.
 */
class PaneSizeSyncTest {
    private val sent = CopyOnWriteArrayList<TermSize>()

    private suspend fun untilSent(count: Int) = withTimeout(2_000) { while (sent.size < count) delay(10) }

    @Test
    fun aNewSizeIsSentAtOnce() = runBlocking {
        val sync = PaneSizeSync()
        val job = launch(Dispatchers.Default) { sync.run(MutableStateFlow(true), { true }) { sent += it } }
        try {
            untilSent(1)
            sync.update(100, 30, 8, 16)
            untilSent(2)
            assertEquals(100, sent.last().cols)
            sync.invalidate()
            untilSent(3)
            assertEquals(100, sent.last().cols)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun aPaneThatMayBeSizedAtLastIsSizedOnTheWakeNotOnATimer() = runBlocking {
        val sync = PaneSizeSync()
        val may = AtomicBoolean(false)
        val job = launch(Dispatchers.Default) { sync.run(MutableStateFlow(true), { may.get() }) { sent += it } }
        try {
            delay(400)
            assertTrue("sent while the pane may not be sized: $sent", sent.isEmpty())
            may.set(true)
            sync.wake()
            untilSent(1)
        } finally {
            job.cancel()
        }
    }

    /** The answer of a call that was out when the size changed must not stand for the new size. */
    @Test
    fun aSizeSetWhileTheCallIsOutIsSentNext() = runBlocking {
        val sync = PaneSizeSync()
        val firstCall = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) {
            sync.run(MutableStateFlow(true), { true }) { size ->
                sent += size
                if (sent.size == 1) {
                    firstCall.complete(Unit)
                    release.await()
                }
            }
        }
        try {
            withTimeout(2_000) { firstCall.await() }
            sync.update(120, 40, 8, 16)
            release.complete(Unit)
            untilSent(2)
            assertEquals(120, sent.last().cols)
        } finally {
            job.cancel()
        }
    }
}
