package me.leaver.rexpocket.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.leaver.rexpocket.core.BackgroundKeep
import me.leaver.rexpocket.core.TailnetPlan
import me.leaver.rexpocket.core.TailnetPolicies
import me.leaver.rexpocket.core.TailnetPolicy
import me.leaver.rexpocket.core.TailnetUse
import me.leaver.rexpocket.net.TailscaleConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors

/**
 * When a tailnet's node runs, as the person sets it: Disconnect and Connect by hand, a tailnet on
 * only when needed that waits for its first host and lingers after its last, and the background
 * choices while the app is away. The control acts on core's plan; the node is a stand-in.
 */
class TailnetControlTest {
    private val thread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + thread)
    private val node = FakeTailnetNode()

    @Volatile private var users = 0
    @Volatile private var away = false
    @Volatile private var now = 1_000_000L
    @Volatile private var joined = true
    @Volatile private var account = "t"
    @Volatile private var stored = TailnetPolicies()
    private var writes = 0
    private val teardowns = mutableListOf<CompletableDeferred<Unit>>()

    @After
    fun close() {
        scope.cancel()
        thread.close()
    }

    private fun control(policies: TailnetPolicies = TailnetPolicies()): TailnetControl {
        stored = policies
        return TailnetControl(
            scope = scope,
            specs = { listOf(TailnetSpec("t", "Test", node, joined, config = { TailscaleConfig(it, "phone") }, policyId = account)) },
            users = { mapOf("t" to users) },
            away = { away },
            changes = emptyList(),
            read = { stored },
            write = {
                stored = it
                writes++
            },
            clock = { now },
            teardowns = { teardowns.toList() },
        )
    }

    private suspend fun waitFor(what: String, check: () -> Boolean) {
        withTimeout(5_000) { while (!check()) delay(20) }
        assertTrue(what, check())
    }

    private suspend fun <T> onScope(block: () -> T): T = scope.async { block() }.await()

    @Test
    fun aTailnetOpenWhileTheAppIsOpenComesUpAtOnce() = runBlocking {
        val control = control()
        assertEquals(TailnetPlan.Up, control.plan("t"))
        onScope { control.begin() }
        waitFor("started") { node.starts.get() == 1 && control.run("t").running }
        assertEquals(1, control.wantedUp())
    }

    @Test
    fun nothingStartsUntilTheScreenOrARestartBegins() = runBlocking {
        val control = control()
        onScope { control.evaluate() }
        delay(100)
        assertEquals(0, node.starts.get())
        assertFalse(control.run("t").running)
    }

    @Test
    fun aTailnetThatIsNotJoinedIsDownAndItsNodeStops() = runBlocking {
        val control = control()
        onScope { control.begin() }
        waitFor("started") { node.starts.get() == 1 && control.run("t").running }
        joined = false
        onScope { control.evaluate() }
        waitFor("stopped") { node.stops.get() == 1 }
        assertEquals(TailnetPlan.Down, control.plan("t"))
        assertFalse(control.run("t").running)
    }

    @Test
    fun disconnectStopsTheNodeAndKeepsItOffUntilConnectedAgain() = runBlocking {
        val control = control()
        onScope { control.begin() }
        waitFor("started") { node.starts.get() == 1 && control.run("t").running }
        onScope { control.disconnect("t") }
        waitFor("stopped") { node.stops.get() == 1 }
        assertTrue(control.isOff("t"))
        assertTrue("kept for the next start", stored.isOff("t"))
        assertEquals(TailnetPlan.Down, control.plan("t"))
        // The plan does not bring it back, whatever uses it.
        users = 2
        onScope { control.evaluate() }
        delay(100)
        assertEquals(1, node.starts.get())
        onScope { control.connect("t") }
        waitFor("started again") { node.starts.get() == 2 && control.run("t").running }
        assertFalse(control.isOff("t"))
        assertFalse("kept for the next start", stored.isOff("t"))
    }

    @Test
    fun aHostConnectedByHandSwitchesItsTailnetBackOn() = runBlocking {
        val control = control(TailnetPolicies().switched("t", on = false))
        assertTrue(control.isOff("t"))
        onScope { control.switchOn("t") }
        assertFalse(control.isOff("t"))
        assertFalse(stored.isOff("t"))
        val written = writes
        onScope { control.switchOn("t") }
        assertEquals("nothing to write when it was on", written, writes)
    }

    @Test
    fun aTailnetDisconnectedAtTheLastStartStaysDownAtThisOne() = runBlocking {
        val control = control(TailnetPolicies().switched("t", on = false))
        users = 1
        onScope { control.begin() }
        delay(150)
        assertEquals(0, node.starts.get())
        assertEquals(0, control.wantedUp())
    }

    @Test
    fun onlyWhenNeededWaitsForItsFirstHostAndLingersAfterItsLast() = runBlocking {
        val control = control(TailnetPolicies().with("t", TailnetPolicy(use = TailnetUse.WhenNeeded)))
        onScope { control.begin() }
        delay(150)
        assertEquals("nothing needs it yet", 0, node.starts.get())
        // A host connects through it: the connect starts the node, and it is up while the host is.
        users = 1
        control.start("t")
        assertEquals(1, node.starts.get())
        onScope { control.evaluate() }
        assertEquals(TailnetPlan.Up, control.plan("t"))
        // The host goes: the tailnet stays up for its linger, from now.
        users = 0
        onScope { control.evaluate() }
        val until = now + TailnetPolicy.DEFAULT_LINGER_MS
        assertEquals(TailnetPlan.Linger(until), control.plan("t"))
        assertEquals(until, control.run("t").lingerUntil)
        assertTrue(control.run("t").running)
        assertEquals(0, node.stops.get())
        // The linger over, it stops.
        now = until + 1
        onScope { control.evaluate() }
        waitFor("stopped after the linger") { node.stops.get() == 1 }
        assertFalse(control.run("t").running)
        assertEquals(null, control.run("t").lingerUntil)
    }

    @Test
    fun eachAccountHasItsOwnChoicesAndItsOwnDisconnect() = runBlocking {
        val control = control()
        account = "t-work"
        onScope { control.disconnect("t") }
        onScope { control.setPolicy("t", TailnetPolicy(use = TailnetUse.WhenNeeded)) }
        assertTrue(control.isOff("t"))
        assertTrue(stored.isOff("t-work"))
        assertFalse(stored.isOff("t"))
        assertEquals(TailnetUse.WhenNeeded, control.policyOf("t").use)
        assertEquals(TailnetUse.WhileOpen, stored.of("t").use)
        // The first account is the tailnet as it was before accounts: its choices were not touched.
        account = "t"
        assertFalse(control.isOff("t"))
        assertEquals(TailnetUse.WhileOpen, control.policyOf("t").use)
        onScope { control.switchOn("t") }
        assertTrue("the other account stays off", stored.isOff("t-work"))
    }

    @Test
    fun restartStopsTheNodeOfTheAccountThatWasAndStartsTheOneThatIs() = runBlocking {
        val control = control()
        onScope { control.begin() }
        // Running is set before the node's start; a restart that overtook it would leave starts at 1.
        waitFor("started") { node.starts.get() == 1 && control.run("t").running }
        account = "t-work"
        onScope { control.restart("t") }
        waitFor("stopped and started again") { node.stops.get() == 1 && node.starts.get() == 2 && control.run("t").running }
    }

    @Test
    fun aLoginIsForgottenOnlyOnceNothingRunsOnIt() = runBlocking {
        val control = control()
        onScope { control.begin() }
        waitFor("started") { node.starts.get() == 1 && control.run("t").running }
        // Another account's login goes while the node runs on: it is not stopped.
        control.forget("t", "t-work")?.join()
        assertEquals(listOf("t-work"), node.forgotten.toList())
        assertEquals(0, node.stops.get())
        // A tailnet that was left is stopped first, under the node's lock, then its login goes.
        joined = false
        onScope { control.evaluate() }
        control.forget("t", "t")?.join()
        assertEquals(listOf("t-work", "t"), node.forgotten.toList())
        assertTrue(node.stops.get() >= 1)
        assertEquals(null, control.forget("nothing", "t"))
    }

    @Test
    fun aHostConnectingDuringTheLingerKeepsTheNode() = runBlocking {
        val control = control(TailnetPolicies().with("t", TailnetPolicy(use = TailnetUse.WhenNeeded)))
        onScope { control.begin() }
        users = 1
        control.start("t")
        onScope { control.evaluate() }
        users = 0
        onScope { control.evaluate() }
        assertTrue(control.run("t").lingerUntil != null)
        users = 1
        onScope { control.evaluate() }
        assertEquals(null, control.run("t").lingerUntil)
        now += TailnetPolicy.DEFAULT_LINGER_MS * 2
        onScope { control.evaluate() }
        delay(100)
        assertEquals(0, node.stops.get())
    }

    @Test
    fun aTailnetKeptConnectedNeverLingersOut() = runBlocking {
        val control = control(TailnetPolicies().with("t", TailnetPolicy(use = TailnetUse.WhenNeeded, lingerMs = null)))
        onScope { control.begin() }
        users = 1
        control.start("t")
        onScope { control.evaluate() }
        users = 0
        onScope { control.evaluate() }
        now += 365L * 24 * 3_600_000
        onScope { control.evaluate() }
        delay(100)
        assertEquals(TailnetPlan.Up, control.plan("t"))
        assertEquals(0, node.stops.get())
    }

    @Test
    fun whileAwayTheBackgroundChoiceDecides() = runBlocking {
        val control = control()
        onScope { control.begin() }
        waitFor("started") { node.starts.get() == 1 && control.run("t").running }
        away = true
        // Follow (the default): up while a host uses it, down when none does.
        users = 1
        assertEquals(TailnetPlan.Up, control.plan("t"))
        users = 0
        assertTrue(control.plan("t") is TailnetPlan.Linger)
        // Off: let go of the tailnet when away, hosts or not.
        onScope { control.setPolicy("t", TailnetPolicy(keep = BackgroundKeep.Off)) }
        users = 1
        assertEquals(TailnetPlan.Down, control.plan("t"))
        waitFor("stopped while away") { node.stops.get() == 1 }
        // Always: up while away with nothing using it, and a restart without a screen counts it.
        onScope { control.setPolicy("t", TailnetPolicy(keep = BackgroundKeep.Always)) }
        users = 0
        assertEquals(TailnetPlan.Up, control.plan("t"))
        assertEquals(1, control.wantedUp())
        waitFor("started for Always") { node.starts.get() == 2 && control.run("t").running }
        // Back in the foreground the open-app choice applies again.
        away = false
        assertEquals(TailnetPlan.Up, control.plan("t"))
    }

    @Test
    fun theChoicesAreKeptAsTheyAreSet() = runBlocking {
        val control = control()
        val choice = TailnetPolicy(use = TailnetUse.WhenNeeded, lingerMs = 15 * 60_000L, keep = BackgroundKeep.Always, notify = false)
        onScope { control.setPolicy("t", choice) }
        assertEquals(choice, control.policyOf("t"))
        assertEquals(choice, stored.of("t"))
        assertEquals(choice, control.policies.value.of("t"))
    }

    /**
     * A node stops only after the connections that went through it are gone: their teardown talks
     * to the host through it. A start in the meantime waits for the stop instead of being handed a
     * node on its way down.
     */
    @Test
    fun aNodeStopsOnlyAfterTheConnectionsThroughItAreGone() = runBlocking {
        val control = control()
        onScope { control.begin() }
        waitFor("started") { node.starts.get() == 1 && control.run("t").running }
        val teardown = CompletableDeferred<Unit>()
        teardowns += teardown
        onScope { control.disconnect("t") }
        delay(150)
        assertEquals("the teardown is still going", 0, node.stops.get())
        val connect = scope.async { control.connect("t") }
        connect.await()
        delay(150)
        assertEquals("the start waits for the stop", 1, node.starts.get())
        teardown.complete(Unit)
        waitFor("stopped, then started again") { node.stops.get() == 1 && node.starts.get() == 2 }
    }

    @Test
    fun stopAllStopsEveryNodeAndNothingStartsUntilTheNextBegin() = runBlocking {
        val control = control()
        onScope { control.begin() }
        waitFor("started") { node.starts.get() == 1 && control.run("t").running }
        onScope { control.stopAll() }
        waitFor("stopped") { node.stops.get() == 1 }
        assertFalse(control.run("t").running)
        onScope { control.evaluate() }
        delay(150)
        assertEquals(1, node.starts.get())
        onScope { control.begin() }
        waitFor("started again") { node.starts.get() == 2 }
    }

    @Test
    fun aStopWhileTheNodeIsStartingLeavesItStopped() = runBlocking {
        node.startMillis = 300
        val control = control()
        onScope { control.begin() }
        waitFor("starting") { node.starts.get() == 1 }
        onScope { control.stopAll() }
        waitFor("stopped after its start") { node.stops.get() == 1 }
        delay(150)
        assertFalse("a start the stop overtook does not say it runs", control.run("t").running)
    }

    @Test
    fun aFailedStartIsSaidAndRestartTriesAgain() = runBlocking {
        val control = control()
        node.startError = "the control server said no"
        onScope { control.begin() }
        waitFor("the plan's start failed") { control.run("t").error != null }
        assertEquals("the control server said no", control.run("t").error)
        assertFalse(control.run("t").running)
        node.startError = null
        onScope { control.retry("t") }
        // Running is set, and the error cleared, before the node's start: wait for that too.
        waitFor("started") { node.starts.get() == 2 && control.run("t").running && control.run("t").error == null }
    }
}
