package me.leaver.rexpocket.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.Desk
import me.leaver.rexpocket.core.Endpoint
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.tabDetails
import me.leaver.rexpocket.data.HomeMarks
import me.leaver.rexpocket.data.HostStore
import me.leaver.rexpocket.data.SavedHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64

/**
 * The app's own flows against a real Rex: RexPocketApp on its real view model and store, connected
 * over the network to a Rex listening without TLS on REX_TEST_HOST:REX_TEST_PORT (127.0.0.1:7297 by
 * default), with a second client at the desk. Skipped when no Rex listens; the `rex-real` workflow
 * runs one. On the JVM there is no libghostty, so no pane is opened here: what is checked is what
 * Rex holds and what the home says.
 */
@RunWith(AndroidJUnit4::class)
class RealRexAppTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val endpoint = Endpoint(
        System.getenv("REX_TEST_HOST")?.takeIf { it.isNotBlank() } ?: "127.0.0.1",
        System.getenv("REX_TEST_PORT")?.toIntOrNull() ?: 7297,
        plaintext = true,
    )
    private lateinit var desk: Desk
    private lateinit var sid: String
    private lateinit var tabs: List<Pair<String, String>>
    private var model: RexViewModel? = null

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    @Before
    fun rex() {
        val up = try {
            Socket().use { it.connect(InetSocketAddress(endpoint.host, endpoint.port), 800); true }
        } catch (_: Exception) {
            false
        }
        assumeTrue("rex plaintext listener on ${endpoint.host}:${endpoint.port} (REX_TEST_HOST/REX_TEST_PORT)", up)
        desk = Desk(endpoint)
        runBlocking {
            desk.connect()
            val made = desk.newSession(tabs = 2)
            sid = made.first
            tabs = made.second
        }
        // A shell reads what is typed only once it has started.
        Thread.sleep(1_500)
    }

    @After
    fun stop() {
        model?.let { m -> compose.disconnectAll(m) }
        if (::desk.isInitialized) desk.close()
    }

    private fun launch(): RexViewModel {
        val app = freshApp()
        val host = SavedHost(id = HOST_ID, label = "real rex", host = endpoint.host, port = endpoint.port, plaintext = true)
        val store = HostStore(app)
        store.upsert(host)
        store.setLastHost(host.id, terminalOpen = false)
        store.setLastSession(host.id, sid)
        app.getSharedPreferences("rexpocket", Context.MODE_PRIVATE).edit().putLong("update.checkedAt", System.currentTimeMillis()).commit()
        val m = launchedModel(compose, app)
        model = m
        compose.setContent { RexPocketApp(m) }
        compose.awaitLive(m, host.id, sid)
        return m
    }

    private fun state(m: RexViewModel): PocketState = m.hostStates.value.getValue(HOST_ID)

    private fun chip(prefix: String) = compose.onNode(hasText(prefix, substring = true) and hasClickAction())

    private fun printf(body: String) = "printf '\\033]7501;$body\\033\\\\'"

    private fun b64(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())

    /**
     * Activity on a real Rex: one tab's program says it is done and another's says it failed and
     * exits with 3. Rex keeps both records (`done` and `error` outlive their program), so the eye
     * shows a Failed and a Done row.
     */
    @Test
    fun activityShowsWhatRealProgramsReported() {
        val m = launch()
        runBlocking {
            desk.type(sid, tabs[0].second, printf("state=done:app=probe:msg=" + b64("all good")) + "\n")
            desk.type(sid, tabs[1].second, "sh -c \"${printf("state=error:app=probe:msg=" + b64("failed: 3 tests")).replace("\"", "\\\"")}; exit 3\"\n")
        }
        compose.awaitThat(20_000) {
            state(m).blockStatus[tabs[0].second]?.state == "done" && state(m).blockStatus[tabs[1].second]?.state == "error"
        }

        chip("Needs you ").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.state_failed)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.state_done)).assertIsDisplayed()
        compose.onNodeWithText("failed: 3 tests").assertIsDisplayed()
        compose.onNodeWithText("all good").assertIsDisplayed()
        // Rex stamps each record, so the age is known even for what happened before the phone looked.
        assertEquals(setOf(tabs[0].second, tabs[1].second), state(m).statusSince.keys.intersect(setOf(tabs[0].second, tabs[1].second)))
    }

    /**
     * The user's report on a real Rex: an agent works (the root record) while one of its tasks is
     * done (a child record), as Rex.app shows such a tab under Working. The phone lists it in
     * Running and, until the result is seen, in Needs you; marked as seen, it is still running.
     * Status details shows Rex's own fields: the child's parent, `effective_app` and `owner`.
     */
    @Test
    fun anAgentAtWorkWithAChildDoneIsRunning() {
        val m = launch()
        val (tab, pane) = tabs[0]
        val reports = printf("state=working:app=claude:msg=" + b64("Refactoring")) + "; " +
            printf("state=done:id=task-1:title=" + b64("Explore") + ":msg=" + b64("Found 3 files"))
        // The shell keeps running a program, so Rex keeps the working record (it drops working
        // records when the program exits or the shell prompts again).
        runBlocking { desk.type(sid, pane, "sh -c \"${reports.replace("\"", "\\\"")}; sleep 120\"\n") }
        compose.awaitThat(20_000) { state(m).records[pane]?.size == 2 }
        val child = state(m).records.getValue(pane).first { it.id == "task-1" }
        assertEquals("", child.parent)
        assertEquals("claude", child.effectiveApp)
        compose.waitForIdle()
        assertTrue(compose.onAllNodes(hasText(string(R.string.filter_running, 1))).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodes(hasText(string(R.string.filter_needs_you, 1))).fetchSemanticsNodes().isNotEmpty())
        compose.runOnUiThread { m.markSeen(HOST_ID, listOf(pane)) }
        compose.awaitThat { compose.onAllNodes(hasText(string(R.string.filter_needs_you, 0))).fetchSemanticsNodes().isNotEmpty() }
        chip("Working ").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Refactoring").assertIsDisplayed()
        val details = tabDetails(state(m), tab) { block -> m.seenMarks.value[HomeMarks.key(HOST_ID, block)] }!!
        val text = details.text("t", System.currentTimeMillis())
        assertTrue(text, text.contains("record task-1") && text.contains("effective_app: claude") && text.contains("home lists: Working"))
        assertTrue("Rex names the foreground process: $text", Regex("owner: \\d+ \\S+").containsMatchIn(text))
    }

    private companion object {
        const val HOST_ID = "real-rex"
    }
}
