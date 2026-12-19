package me.leaver.rexpocket.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When Find searches again as the terminal's content changes. */
@OptIn(ExperimentalCoroutinesApi::class)
class FindRefreshTest {
    @Test
    fun outputThatNeverRestsIsStillSearchedEveryInterval() = runTest {
        val changes = Channel<Unit>(Channel.CONFLATED)
        val refreshedAt = mutableListOf<Long>()
        backgroundScope.launch { changes.refreshAtMostEvery(400) { refreshedAt += currentTime } }

        // Output every 100 ms for two seconds: never a 400 ms rest.
        repeat(20) {
            changes.trySend(Unit)
            delay(100)
        }
        assertTrue("searched while the output went on: $refreshedAt", refreshedAt.count { it < 1900 } >= 3)
        assertTrue("no more often than the interval: $refreshedAt", refreshedAt.zipWithNext().all { (a, b) -> b - a >= 400 })

        // And once more after it stops, then not again.
        advanceUntilIdle()
        assertTrue("searched after the last output: $refreshedAt", refreshedAt.last() >= 1900)
        val searches = refreshedAt.size
        advanceTimeBy(10_000)
        assertEquals(searches, refreshedAt.size)
    }

    @Test
    fun aBurstIsOneSearchAfterTheInterval() = runTest {
        val changes = Channel<Unit>(Channel.CONFLATED)
        val refreshedAt = mutableListOf<Long>()
        backgroundScope.launch { changes.refreshAtMostEvery(400) { refreshedAt += currentTime } }

        repeat(5) {
            changes.trySend(Unit)
            delay(10)
        }
        advanceTimeBy(1000)
        assertEquals(listOf(400L), refreshedAt)
    }

    @Test
    fun withoutChangesNothingIsSearched() = runTest {
        val changes = Channel<Unit>(Channel.CONFLATED)
        var searches = 0
        backgroundScope.launch { changes.refreshAtMostEvery(400) { searches++ } }
        advanceTimeBy(5000)
        assertEquals(0, searches)
    }
}
