package me.leaver.rexpocket.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A tab of a session the phone never opened has its program's state on the home: an agent there
 * that starts working is in Running, one that asks is in Needs you, and so is one that is done,
 * within the status sweep's bound. On a person's Mac the phone heard status events only from the
 * sessions it had opened; the other sessions' tabs showed no state at all. The Rex here, like the
 * Mac's, sends block events only to the sessions a client attached.
 */
class UnopenedStatusTest {
    @Test
    fun aTabNeverOpenedOnThePhoneShowsWhatItsProgramReports() = runBlocking<Unit> {
        val rex = StatusRex(blockEventsOnlyWhenAttached = true)
        val phone = PocketSession(rex.endpoint, statusSweepMs = SWEEP_MS)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val (opened, _) = rex.newSession(tabs = 1)
            val (other, tabs) = rex.newSession(tabs = 2)
            val (tab, block) = tabs[1]
            phone.start(scope, preferredSessionId = opened)
            withTimeout(15_000) { phone.awaitReady() }
            phone.setActive(true)
            phone.openSession(opened)

            suspend fun until(what: String, ok: (PocketState) -> Boolean) {
                withTimeoutOrNull(SWEEP_BOUND_MS) { while (!ok(phone.state.value)) delay(50) }
                    ?: throw AssertionError("$what never happened: records=${phone.state.value.records}")
            }
            fun running(st: PocketState) = runningItems(st).map { it.window.id }
            fun needsYou(st: PocketState) = needsYouSections(st) { _, _ -> false }.flatMap { s -> s.items.map { it.window.id } }

            // Read once before it reports: the phone has the tab and its idle pane.
            until("the other session's tab known") { st -> st.views[other]?.windows?.any { it.id == tab } == true }
            delay(1_000)

            rex.report(block, "working", app = "omp")
            until("the unopened tab in Running") { tab in running(it) }

            rex.report(block, "blocked", kind = "permission", app = "omp", msg = "Allow bash: npm test?")
            until("the unopened tab in Needs you, blocked") { it.blockStatus[block]?.state == "blocked" && tab in needsYou(it) }

            rex.report(block, "done", app = "omp")
            until("the unopened tab done, in Needs you and out of Running") {
                it.blockStatus[block]?.state == "done" && tab in needsYou(it) && tab !in running(it)
            }
        } finally {
            phone.stop()
            scope.cancel()
            rex.close()
        }
    }

    /**
     * A tab whose agent's title spins is Working on the home even when Rex holds no record for it,
     * in a session the phone opened and in one it did not. The program reports working, a prompt
     * mark makes Rex drop that record, and the program's title goes on spinning, as omp's did on
     * the Mac that listed it Working.
     */
    @Test
    fun aSpinningTitleIsWorkingWhenRexDroppedTheRecord() = runBlocking<Unit> {
        val rex = StatusRex(blockEventsOnlyWhenAttached = true)
        val phone = PocketSession(rex.endpoint, statusSweepMs = SWEEP_MS)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val (opened, mine) = rex.newSession(tabs = 1)
            val (other, theirs) = rex.newSession(tabs = 1)
            phone.start(scope, preferredSessionId = opened)
            withTimeout(15_000) { phone.awaitReady() }
            phone.setActive(true)
            phone.openSession(opened)
            fun running(st: PocketState) = runningItems(st).map { it.window.id }
            suspend fun until(what: String, ok: (PocketState) -> Boolean) {
                withTimeoutOrNull(SWEEP_BOUND_MS) { while (!ok(phone.state.value)) delay(50) }
                    ?: throw AssertionError("$what never happened: records=${phone.state.value.records} titles=${phone.state.value.titles}")
            }
            until("both sessions known") { st -> other in st.views && opened in st.views }
            delay(1_000)
            for ((sid, tabs) in listOf(opened to mine, other to theirs)) {
                val (tab, block) = tabs[0]
                rex.report(block, "working", app = "omp")
                rex.dropRecords(block, listOf(""), reason = "prompt")
                rex.setTitle(block, "π ⠇ 🔑 ROTATE: Rotate preview")
                until("$sid's spinning tab in Working") { tab in running(it) && it.blockStatus[block]?.state == "working" }
                rex.setTitle(block, "π 🔑 ROTATE: Rotate preview")
                until("$sid's settled tab out of Working") { tab !in running(it) }
            }
        } finally {
            phone.stop()
            scope.cancel()
            rex.close()
        }
    }

    private companion object {
        /** The sweep's interval here, so the tests need not wait the 12 s of a phone on screen. */
        const val SWEEP_MS = 500L

        /** Room for the sweep and its round trips. */
        const val SWEEP_BOUND_MS = 20_000L
    }
}

/**
 * What the sweep costs: a pane whose program says it works or asks needs no title read, as a
 * spinning title only stands in for a record Rex no longer holds (withTitleWork).
 */
class SweepCostTest {
    @Test
    fun aPaneWithAWorkingRecordIsNotAskedItsTitle() = runBlocking<Unit> {
        val rex = StatusRex(blockEventsOnlyWhenAttached = true)
        val phone = PocketSession(rex.endpoint, statusSweepMs = 400)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val (opened, _) = rex.newSession(tabs = 1)
            val (_, tabs) = rex.newSession(tabs = 1)
            val (_, block) = tabs[0]
            rex.report(block, "working", app = "omp")
            phone.start(scope, preferredSessionId = opened)
            withTimeout(15_000) { phone.awaitReady() }
            phone.openSession(opened)
            fun count(method: String) = rex.calls.count { it.startsWith("com.superlogical.terminal.$method") && it.endsWith(block) }
            withTimeout(30_000) { while (count("program_status") < 4) delay(50) }
            assertEquals("working in the unopened tab", "working", phone.state.value.blockStatus[block]?.state)
            // The first read takes the title with everything else; the sweeps after it do not.
            assertEquals("title reads", 1, count("title"))
            // A pane with no record is asked its title again: a spinner may be all it says.
            rex.report(block, null)
            val before = count("title")
            withTimeout(30_000) { while (count("title") < before + 2) delay(50) }
        } finally {
            phone.stop()
            scope.cancel()
            rex.close()
        }
    }
}
