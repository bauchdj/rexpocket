package me.leaver.rexpocket.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalRetirementsTest {
    @Test
    fun aHostIsPendingUntilItsTerminalIsLetGo(): Unit = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[Job]))
        try {
            val retirements = TerminalRetirements(scope)
            val retirement = Job()
            retirements.add("a", retirement)
            assertNotNull(retirements["a"])
            val pending = retirements["a"]!!
            assertNull(retirements["b"])
            yield()
            assertFalse(pending.isCompleted)

            retirement.complete()
            withTimeout(5_000) { pending.join() }
            assertNull(retirements["a"])
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aLaterRetirementOfTheHostAlsoWaitsForTheEarlierOne(): Unit = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[Job]))
        try {
            val retirements = TerminalRetirements(scope)
            val first = Job()
            val second = Job()
            retirements.add("a", first)
            retirements.add("a", second)
            second.complete()
            yield()
            val pending = retirements["a"]!!
            assertFalse("the first screen is still letting go", pending.isCompleted)

            first.complete()
            withTimeout(5_000) { pending.join() }
            assertTrue(pending.isCompleted)
            assertNull(retirements["a"])
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aTerminalRetiredBeforeSwitchingHostIsPendingUnderThatHost(): Unit = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[Job]))
        try {
            val retirements = TerminalRetirements(scope)
            var selected = "a"
            val coordinator = TerminalCoordinator(scope) { retirements.add(selected, it) }
            val letGo = CompletableDeferred<Unit>()
            coordinator.retire { letGo.await() }
            selected = "b"
            yield()

            val pending = retirements["a"]
            assertNotNull("a screen opening a waits for it", pending)
            assertNull(retirements["b"])
            assertFalse(pending!!.isCompleted)

            letGo.complete(Unit)
            withTimeout(5_000) { pending.join() }
            assertNull(retirements["a"])
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aStreamDisposedIsPendingUnderItsHost(): Unit = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[Job]))
        try {
            val retirements = TerminalRetirements(scope)
            val coordinator = TerminalCoordinator(scope) { retirements.add("a", it) }
            val letGo = CompletableDeferred<Unit>()
            val stream = coordinator.startStream(release = { letGo.await() }) { awaitCancellation() }
            yield()
            assertNull(retirements["a"])

            coordinator.finishStream(stream)
            val pending = retirements["a"]
            assertNotNull(pending)
            yield()
            assertFalse(pending!!.isCompleted)

            letGo.complete(Unit)
            withTimeout(5_000) { pending.join() }
            assertNull(retirements["a"])
        } finally {
            scope.cancel()
        }
    }
}
