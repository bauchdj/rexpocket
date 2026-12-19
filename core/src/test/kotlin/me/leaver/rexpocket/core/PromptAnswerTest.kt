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
 * Approve and Deny type an agent's own keys, and only into the prompt the person saw: the pane's
 * records are read from Rex again first, and a prompt that is another one, or none, gets nothing.
 */
class PromptAnswerTest {
    private var now = 1_700_000_000_000L

    private fun withRex(body: suspend (StatusRex, PocketSession, String) -> Unit) = runBlocking {
        val rex = StatusRex(clock = { now })
        val phone = PocketSession(rex.endpoint)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val (sid, tabs) = rex.newSession(tabs = 2)
            phone.start(scope, preferredSessionId = sid)
            withTimeout(15_000) { phone.awaitReady() }
            phone.setActive(true)
            // The second tab's pane: not the one on screen, as a notification's pane need not be.
            body(rex, phone, sid + " " + tabs[1].second)
        } finally {
            phone.stop()
            scope.cancel()
            rex.close()
        }
    }

    /** The prompt the phone has for [block], once it has a blocked record there: what its row or notification was made from. */
    private suspend fun PocketSession.prompt(block: String): ProgramRecord =
        withTimeoutOrNull(10_000) {
            while (state.value.blockStatus[block]?.state != "blocked") delay(20)
            state.value.blockStatus.getValue(block)
        } ?: throw AssertionError("no blocked record for $block: ${state.value.records}")

    @Test
    fun approveTypesTheAgentsKeyIntoThePromptThePersonSaw() = withRex { rex, phone, ids ->
        val (sid, block) = ids.split(" ")
        rex.report(block, "blocked", kind = "permission", app = "claude", msg = "Allow Bash?")
        val stamp = promptStamp(phone.prompt(block))
        assertEquals(PromptAnswer.Sent, phone.answerPrompt(sid, block, stamp, approve = true))
        assertEquals(listOf("$block enter"), rex.typed.toList())
    }

    @Test
    fun denyTypesTheDenyKey() = withRex { rex, phone, ids ->
        val (sid, block) = ids.split(" ")
        rex.report(block, "blocked", kind = "permission", app = "codex", msg = "Run npm test?")
        val stamp = promptStamp(phone.prompt(block))
        assertEquals(PromptAnswer.Sent, phone.answerPrompt(sid, block, stamp, approve = false))
        assertEquals(listOf("$block escape"), rex.typed.toList())
    }

    @Test
    fun codexApproveIsTheLetterY() = withRex { rex, phone, ids ->
        val (sid, block) = ids.split(" ")
        rex.report(block, "blocked", kind = "permission", app = "codex", msg = "Run npm test?")
        val stamp = promptStamp(phone.prompt(block))
        assertEquals(PromptAnswer.Sent, phone.answerPrompt(sid, block, stamp, approve = true))
        assertEquals(listOf("$block key_y"), rex.typed.toList())
    }

    @Test
    fun aProgramThatAsksAgainIsAskingSomethingNew() = withRex { rex, phone, ids ->
        val (sid, block) = ids.split(" ")
        rex.report(block, "blocked", kind = "permission", app = "claude", msg = "Allow Bash?")
        val seen = promptStamp(phone.prompt(block))
        // The same question, a moment later: the person did not see this one.
        now += 5_000
        rex.report(block, "blocked", kind = "permission", app = "claude", msg = "Allow Bash?")
        assertEquals(PromptAnswer.Changed, phone.answerPrompt(sid, block, seen, approve = true))
        assertEquals(emptyList<String>(), rex.typed.toList())
    }

    @Test
    fun aProgramThatStoppedAskingGetsNothing() = withRex { rex, phone, ids ->
        val (sid, block) = ids.split(" ")
        rex.report(block, "blocked", kind = "permission", app = "claude", msg = "Allow Bash?")
        val stamp = promptStamp(phone.prompt(block))
        now += 1_000
        rex.report(block, "working", app = "claude")
        assertEquals(PromptAnswer.Changed, phone.answerPrompt(sid, block, stamp, approve = true))
        rex.report(block, null)
        assertEquals(PromptAnswer.Changed, phone.answerPrompt(sid, block, stamp, approve = false))
        assertEquals(emptyList<String>(), rex.typed.toList())
    }

    @Test
    fun aPromptThatTakesOtherKeysIsNeverAnswered() = withRex { rex, phone, ids ->
        val (sid, block) = ids.split(" ")
        rex.report(block, "blocked", kind = "permission", app = "omp", msg = "Review plan: Split the parser")
        val stamp = promptStamp(phone.prompt(block))
        assertEquals(PromptAnswer.Changed, phone.answerPrompt(sid, block, stamp, approve = true))
        assertEquals(emptyList<String>(), rex.typed.toList())
    }

    @Test
    fun aPaneThatCannotBeReadIsNotSent() = withRex { rex, phone, ids ->
        val (sid, block) = ids.split(" ")
        rex.report(block, "blocked", kind = "permission", app = "claude", msg = "Allow Bash?")
        val stamp = promptStamp(phone.prompt(block))
        rex.refuse("com.superlogical.terminal.program_status")
        assertEquals(PromptAnswer.NotSent, phone.answerPrompt(sid, block, stamp, approve = true))
        assertEquals(emptyList<String>(), rex.typed.toList())
    }

    @Test
    fun noConnectionIsNotSent() = runBlocking {
        val session = PocketSession(Endpoint("127.0.0.1", 1, plaintext = true))
        assertEquals(PromptAnswer.NotSent, session.answerPrompt("s", "b", "stamp", approve = true))
    }
}
