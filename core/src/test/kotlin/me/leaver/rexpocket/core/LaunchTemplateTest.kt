package me.leaver.rexpocket.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchTemplateTest {
    private val shell = "exec \"\${SHELL:-sh}\" -l"

    @Test
    fun theLineGoesToTheDirectoryRunsTheCommandAndLeavesAShell() {
        assertEquals("cd ~/'src/api' && claude; $shell", LaunchTemplate("1", "api", "~/src/api", "claude").script())
        assertEquals("cd '/srv/it'\\''s here'; $shell", LaunchTemplate("1", "x", "/srv/it's here", "").script())
        assertEquals("npm run dev | tee log; $shell", LaunchTemplate("1", "x", "", "npm run dev | tee log").script())
        assertEquals("cd ~; $shell", LaunchTemplate("1", "x", "~", "").script())
        assertEquals("cd ~/; $shell", LaunchTemplate("1", "x", "~/", "").script())
        // A `~` that is not the home directory's is quoted like any other character.
        assertEquals("cd '~bob/x'; $shell", LaunchTemplate("1", "x", "~bob/x", "").script())
    }

    @Test
    fun theBlockIsRexsShellWithTheLineAsItsCommand() {
        val block = LaunchTemplate("1", "api", "~/src", "claude").block()
        assertEquals(LaunchTemplate.SHELL_FLAVOR, block.getString("flavor"))
        val options = block.getJSONObject("options")
        val command = options.getJSONArray("command")
        assertEquals(listOf("sh", "-c", "cd ~/'src' && claude; $shell"), List(command.length()) { command.getString(it) })
        assertTrue("the person's startup files are read, for the PATH their terminals have", options.getBoolean("interactive"))
    }

    @Test
    fun templatesReadBackAndBadOnesAreLeftOut() {
        val list = listOf(LaunchTemplate("a", "api", "~/api", "claude"), LaunchTemplate("b", "web", "", "npm run dev"))
        assertEquals(list, LaunchTemplate.decode(JSONArray(LaunchTemplate.encode(list).toString())))
        val bad = JSONArray()
            .put(JSONObject().put("name", "").put("command", "x"))
            .put(JSONObject().put("name", "nothing to do"))
            .put(JSONObject().put("name", "n").put("command", 3))
            .put("not an object")
        assertEquals(emptyList<LaunchTemplate>(), LaunchTemplate.decode(bad))
        assertNull(LaunchTemplate.fromJson(JSONObject().put("name", "x".repeat(LaunchTemplate.MAX_NAME + 1)).put("command", "y")))
    }

    @Test
    fun aTemplateIsKeptAsItWasStoredByAnInstalledApp() {
        // The shape LaunchTemplateStore keeps per host: an array of id, name, directory and command.
        val stored = """[{"id":"t1","name":"api","directory":"~/api","command":"claude"},{"id":"t2","name":"web","directory":"","command":"npm run dev"}]"""
        assertEquals(
            listOf(LaunchTemplate("t1", "api", "~/api", "claude"), LaunchTemplate("t2", "web", "", "npm run dev")),
            LaunchTemplate.decode(JSONArray(stored)),
        )
    }

    @Test
    fun aTemplateWithoutAnIdGetsOneAndTheListIsCapped() {
        val named = LaunchTemplate.fromJson(JSONObject().put("name", "api").put("command", "claude"))!!
        assertTrue(named.id.isNotBlank())
        val many = JSONArray().apply {
            repeat(LaunchTemplate.MAX_ITEMS + 5) { put(JSONObject().put("id", "t$it").put("name", "n$it").put("command", "c")) }
        }
        assertEquals(LaunchTemplate.MAX_ITEMS, LaunchTemplate.decode(many).size)
    }

    @Test
    fun theTabIsLabelledWithTheNameAsLongAsRexTakesOne() {
        assertEquals("api", LaunchTemplate("1", "  api ", "", "claude").tabLabel)
        assertEquals(LaunchTemplate.MAX_LABEL, LaunchTemplate("1", "n".repeat(LaunchTemplate.MAX_LABEL + 10), "", "c").tabLabel.length)
    }

    @Test
    fun aTemplateOpensATabLabelledWithItsNameThatRunsItsCommandInItsDirectory(): Unit = runBlocking {
        FakeMultiSessionRex(linkedMapOf("session:1" to mutableListOf(FakeWindow("win:1", "alpha", mutableListOf("block:1"))))).use { rex ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val session = PocketSession(rex.endpoint)
            try {
                session.start(scope)
                withTimeout(5_000) { session.state.first { it.phase == Phase.Live && "session:1" in it.views } }
                val template = LaunchTemplate("t", "agent here", "~/src/api", "claude")

                session.newWindow(template)

                val asked = rex.newWindows.single()
                assertEquals("session:1", asked.getString("session_id"))
                assertEquals("agent here", asked.getString("window_label"))
                val block = asked.getJSONObject("layout").getJSONObject("block")
                assertTrue(block.toString(), template.block().similar(block))
                val tab = withTimeout(5_000) {
                    session.state.first { st -> st.views["session:1"]?.windows?.any { it.label == "agent here" } == true }
                }.views.getValue("session:1").windows.last()
                assertEquals("agent here", tab.label)
            } finally {
                session.stop()
                scope.cancel()
            }
        }
    }

    @Test
    fun aBlankTabAsksForAShellWithoutALabel(): Unit = runBlocking {
        FakeMultiSessionRex(linkedMapOf("session:1" to mutableListOf(FakeWindow("win:1", "alpha", mutableListOf("block:1"))))).use { rex ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val session = PocketSession(rex.endpoint)
            try {
                session.start(scope)
                withTimeout(5_000) { session.state.first { it.phase == Phase.Live && "session:1" in it.views } }

                session.newWindow()

                val asked = rex.newWindows.single()
                assertFalse(asked.has("window_label"))
                val block = asked.getJSONObject("layout").getJSONObject("block")
                assertEquals(LaunchTemplate.SHELL_FLAVOR, block.getString("flavor"))
                assertFalse(block.has("options"))
            } finally {
                session.stop()
                scope.cancel()
            }
        }
    }

    @Test
    fun aTemplateCanStartASessionWithItsTab(): Unit = runBlocking {
        FakeMultiSessionRex(linkedMapOf("session:1" to mutableListOf(FakeWindow("win:1", "alpha", mutableListOf("block:1"))))).use { rex ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val session = PocketSession(rex.endpoint)
            try {
                session.start(scope)
                withTimeout(5_000) { session.state.first { it.phase == Phase.Live && "session:1" in it.views } }
                val template = LaunchTemplate("t", "agent here", "~/src/api", "claude")

                session.createShell(null, template)

                val window = rex.createdSessions.single().getJSONArray("initial_windows").getJSONObject(0)
                assertEquals("agent here", window.getString("window_label"))
                assertTrue(template.block().similar(window.getJSONObject("layout").getJSONObject("block")))
                val opened = withTimeout(5_000) { session.state.first { it.activeSessionId == "session:2" && it.view != null } }
                assertEquals("agent here", opened.view!!.windows.single().label)
            } finally {
                session.stop()
                scope.cancel()
            }
        }
    }
}
