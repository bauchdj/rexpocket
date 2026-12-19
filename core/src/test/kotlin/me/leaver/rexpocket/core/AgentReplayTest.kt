package me.leaver.rexpocket.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Base64

/**
 * Coding agents' status reports replayed through Rex, step by step, as each agent writes them in a
 * real run (the fixtures in `agent-replays/`, from the agents' source or a capture): working,
 * blocked, working, done and idle across turns, with child records where an agent uses them. After
 * each step the phone's records must be Rex's, and the home's lists what Rex's own records imply -
 * Running when any record works, Needs you when one is blocked or a done or failed one was not
 * seen - and, at an `expect` line, what the fixture says.
 *
 * Fixture lines: `report <pairs>` is one OSC 7501 report (`| msg=` and `| title=` plain text, the
 * harness encodes them); `drop <id>...` is Rex dropping those records itself (`(root)` the root),
 * as when the program exits or the shell prompts; `see` is the person looking at the pane; `expect
 * running|needs-you|both|none` is the home's lists for the tab; `answers <approve> <deny>|none` is
 * the keys Approve and Deny type for the pane's record now (`none`: the pane's prompt gets no
 * Approve and Deny).
 */
class AgentReplayTest {
    private class World(val rex: StatusRex, val phone: PocketSession, val tab: String, val block: String)

    /** One line of a fixture. */
    private sealed interface Step {
        data class Report(val pairs: String) : Step
        data class Drop(val ids: List<String>) : Step
        data object See : Step
        data class Answers(val keys: Pair<List<String>, List<String>>?) : Step
        data class Expect(val running: Boolean, val needsYou: Boolean) : Step
    }

    private companion object {
        fun load(name: String): List<Step> {
            val text = AgentReplayTest::class.java.classLoader.getResource("agent-replays/$name.replay")!!.readText()
            return text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { line ->
                when {
                    line == "see" -> Step.See
                    line.startsWith("drop ") -> Step.Drop(line.removePrefix("drop ").split(' ').filter { it.isNotEmpty() }.map { if (it == "(root)") "" else it })
                    line.startsWith("answers ") -> when (val keys = line.removePrefix("answers ").trim().split(' ')) {
                        listOf("none") -> Step.Answers(null)
                        else -> Step.Answers(listOf(keys[0]) to listOf(keys[1]))
                    }
                    line.startsWith("expect ") -> when (val what = line.removePrefix("expect ").trim()) {
                        "none" -> Step.Expect(running = false, needsYou = false)
                        "running" -> Step.Expect(running = true, needsYou = false)
                        "needs-you" -> Step.Expect(running = false, needsYou = true)
                        "both" -> Step.Expect(running = true, needsYou = true)
                        else -> error("expect $what")
                    }
                    line.startsWith("report ") -> {
                        val parts = line.removePrefix("report ").split("|").map { it.trim() }
                        val text = parts.drop(1).joinToString("") { part ->
                            val key = part.substringBefore('=')
                            require(key == "msg" || key == "title") { part }
                            ":$key=" + Base64.getEncoder().encodeToString(part.substringAfter('=').toByteArray())
                        }
                        Step.Report(parts[0] + text)
                    }
                    else -> error("unknown step: $line")
                }
            }
        }

        fun records(rexRecords: JSONArray) = parseProgramRecords(JSONObject().put("records", rexRecords))

        fun shape(records: List<ProgramRecord>) = records.map { listOf(it.id, it.state, it.kind.orEmpty(), it.msg.orEmpty()) }.sortedBy { it[0] }
    }

    /** Rex is told the report as the protocol reads it: pairs, the text in base64. */
    private fun report(world: World, pairs: String) {
        val kv = pairs.split(':').associate { it.substringBefore('=') to it.substringAfter('=') }
        fun text(key: String) = kv[key]?.let { String(Base64.getDecoder().decode(it)) }
        val state = kv.getValue("state").takeIf { it != "clear" }
        world.rex.report(world.block, state, kind = kv["kind"], msg = text("msg"), app = kv["app"], title = text("title"), id = kv["id"] ?: "")
    }

    private suspend fun play(world: World, name: String) {
        val rex = world.rex
        val phone = world.phone
        val block = world.block
        // The person's seen marks, as the home keeps them.
        var mark: String? = null
        val seen: SeenCheck = { b, record -> b == block && markCovers(mark, record) }

        fun check(where: String, fixture: Step.Expect?) {
            val st = phone.state.value
            val rexRecords = records(rex.programStatus(block))
            // What Rex's own records imply, record by record.
            val implied = Step.Expect(
                running = rexRecords.any { it.state == "working" },
                needsYou = rexRecords.any { it.state == "blocked" || ((it.state == "done" || it.state == "error") && !markCovers(mark, it)) },
            )
            val got = Step.Expect(
                running = runningItems(st, seen).any { it.window.id == world.tab },
                needsYou = needsYouSections(st, seen).any { s -> s.items.any { it.window.id == world.tab } },
            )
            assertEquals("$where: what Rex's records imply (${shape(rexRecords)}; phone ${st.records[block]}; mark $mark)", implied, got)
            if (fixture != null) assertEquals("$where: what the fixture says", fixture, got)
        }

        for ((i, step) in load(name).withIndex()) {
            val where = "$name step ${i + 1} ($step)"
            when (step) {
                is Step.Report, is Step.Drop -> {
                    if (step is Step.Report) report(world, step.pairs) else rex.dropRecords(block, (step as Step.Drop).ids)
                    // The phone has what Rex has: every record, as Rex lists it.
                    withTimeoutOrNull(10_000) {
                        while (shape(records(rex.programStatus(block))) != shape(phone.state.value.records[block].orEmpty())) delay(50)
                    } ?: throw AssertionError("$where: the phone never had Rex's records: rex=${rex.programStatus(block)} phone=${phone.state.value.records[block]}")
                    check(where, null)
                }
                Step.See -> mark = mergeMarks(mark, seenMark(phone.state.value.records[block].orEmpty()))
                is Step.Expect -> check(where, step)
                is Step.Answers -> {
                    val keys = approvalKeys(phone.state.value.records[block].orEmpty().firstOrNull { it.id.isEmpty() })
                    assertEquals("$where: the keys Approve and Deny type", step.keys, keys?.let { it.approve.map(PromptKey::code) to it.deny.map(PromptKey::code) })
                }
            }
        }
    }

    private fun replay(name: String) = runBlocking {
        val rex = StatusRex()
        val phone = PocketSession(rex.endpoint)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val (sid, tabs) = rex.newSession(tabs = 1)
            val (tab, block) = tabs[0]
            phone.start(scope, preferredSessionId = sid)
            withTimeout(15_000) { phone.awaitReady() }
            phone.setActive(true)
            play(World(rex, phone, tab, block), name)
        } finally {
            phone.stop()
            scope.cancel()
            rex.close()
        }
    }

    @Test
    fun omp() = replay("omp")

    @Test
    fun codex() = replay("codex")

    @Test
    fun claudeCode() = replay("claude-code")

    @Test
    fun anAgentWithChildRecords() = replay("subagents")

    /** Every other fixture in the directory: captures added later. */
    @Test
    fun everyCapturedFixture() {
        val dir = java.io.File(AgentReplayTest::class.java.classLoader.getResource("agent-replays")!!.toURI())
        val named = setOf("omp", "codex", "claude-code", "subagents")
        for (file in dir.listFiles().orEmpty().filter { it.name.endsWith(".replay") }.sortedBy { it.name }) {
            val name = file.name.removeSuffix(".replay")
            if (name !in named) replay(name)
        }
    }
}
