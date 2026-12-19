package me.leaver.rexpocket.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

class ClientOpenSessionTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun opener(openUrl: suspend (String) -> Unit = {}) = ClientOpen(
        { error("No route is needed for a URL") }, { error("No data socket is needed for a URL") },
        temporary.newFolder(), openUrl, { error("No file is opened here") },
    )

    private suspend fun <T> withPhone(rex: OpenSessionRex, opener: ClientOpen, block: suspend (PocketSession) -> T): T {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = PocketSession(rex.endpoint, clientOpen = opener)
        try {
            session.start(scope)
            withTimeout(10_000) { session.awaitReady() }
            return block(session)
        } finally {
            session.stop()
            scope.cancel()
        }
    }

    @Test
    fun theLiveConnectionAsksForTheOpenRevisionAndOffersItsActionWithTheServerActionsRead(): Unit = runBlocking {
        OpenSessionRex().use { rex ->
            withPhone(rex, opener()) { session ->
                val state = withTimeout(5_000) { session.state.first { it.serverActions.isNotEmpty() } }
                assertEquals(ClientOpen.API_REVISION, rex.hello.await().getInt("api_revision"))
                assertEquals(listOf("leaf_open"), state.serverActions.map { it.name })
                val keymap = rex.keymaps.single()
                assertEquals("all", keymap.getString("server_actions"))
                val offered = keymap.getJSONArray("actions")
                assertEquals(1, offered.length())
                assertEquals("client.url.open", offered.getJSONObject(0).getString("name"))
                assertEquals("client", offered.getJSONObject(0).getString("kind"))
            }
        }
    }

    @Test
    fun aServerThatNegotiatesBelowTheOpenRevisionIsNotOfferedTheAction(): Unit = runBlocking {
        OpenSessionRex(revision = SERVER_ACTIONS_API_REVISION).use { rex ->
            withPhone(rex, opener()) { session ->
                withTimeout(5_000) { session.state.first { it.serverActions.isNotEmpty() } }
                val keymap = rex.keymaps.single()
                assertEquals("all", keymap.getString("server_actions"))
                assertFalse(keymap.has("actions"))
            }
        }
    }

    @Test
    fun theActionIsOfferedAgainWhenTheKeymapIsReadAgain(): Unit = runBlocking {
        OpenSessionRex().use { rex ->
            withPhone(rex, opener()) { session ->
                withTimeout(5_000) { session.state.first { it.serverActions.isNotEmpty() } }
                rex.hash.set("hash-2")
                rex.send("keymap_changed", JSONObject().put("generation", 2).put("hash", "hash-2"))
                withTimeout(5_000) { while (rex.keymaps.size < 2) delay(10) }
                assertEquals("client.url.open", rex.keymaps[1].getJSONArray("actions").getJSONObject(0).getString("name"))
            }
        }
    }

    @Test
    fun aRequestFromTheDeskOpensTheUrlAndIsAnsweredOnTheLiveConnection(): Unit = runBlocking {
        OpenSessionRex().use { rex ->
            val opened = CompletableDeferred<String>()
            withPhone(rex, opener(openUrl = { opened.complete(it) })) { session ->
                withTimeout(5_000) { session.state.first { it.serverActions.isNotEmpty() } }
                rex.send("client_perform_requested", perform("call:1", "https://example.com/docs"))
                assertEquals("https://example.com/docs", withTimeout(5_000) { opened.await() })
                val reply = rex.reply("call:1")
                assertTrue(reply.has("result"))
                assertTrue(reply.isNull("result"))
                assertNull(session.state.value.notice)
            }
        }
    }

    @Test
    fun anOpenThatIsStillRunningDoesNotHoldUpRexsOtherEvents(): Unit = runBlocking {
        OpenSessionRex().use { rex ->
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            withPhone(rex, opener(openUrl = { entered.complete(Unit); release.await() })) { session ->
                withTimeout(5_000) { session.state.first { it.serverActions.isNotEmpty() } }
                rex.send("client_perform_requested", perform("call:slow", "https://example.com/slow"))
                withTimeout(5_000) { entered.await() }
                rex.hash.set("hash-2")
                rex.actions.set(
                    JSONArray()
                        .put(JSONObject().put("name", "leaf_open").put("kind", "lua").put("title", "Leaf: Open Document…"))
                        .put(JSONObject().put("name", "leaf_play").put("kind", "lua").put("title", "Leaf: Read Aloud / Pause")),
                )
                rex.send("keymap_changed", JSONObject().put("generation", 2).put("hash", "hash-2"))
                withTimeout(5_000) { session.state.first { it.serverActions.size == 2 } }
                assertTrue("The open was answered before it finished", rex.replies.none { it.optString("call_id") == "call:slow" })
                release.complete(Unit)
                assertTrue(rex.reply("call:slow").isNull("result"))
            }
        }
    }

    @Test
    fun aRefusedOpenIsAnsweredWithTheReasonAndNeverAsSuccess(): Unit = runBlocking {
        OpenSessionRex().use { rex ->
            var launched = false
            withPhone(rex, opener(openUrl = { launched = true })) { session ->
                withTimeout(5_000) { session.state.first { it.serverActions.isNotEmpty() } }
                rex.send("client_perform_requested", perform("call:bad", "javascript:alert(1)"))
                val reply = rex.reply("call:bad")
                assertEquals("not_supported", reply.getJSONObject("error").getString("code"))
                assertFalse(reply.has("result"))
                assertFalse(launched)
            }
        }
    }

    @Test
    fun questionsFromActionsStillReachTheUserOnTheOpenRevision(): Unit = runBlocking {
        OpenSessionRex().use { rex ->
            withPhone(rex, opener()) { session ->
                withTimeout(5_000) { session.state.first { it.serverActions.isNotEmpty() } }
                rex.send(
                    "client_prompt_requested",
                    JSONObject().put("call_id", "prompt-1").put("action", "leaf_agent").put("timeout_ms", 60_000)
                        .put("prompt", JSONObject().put("kind", "input").put("title", "Name")),
                )
                val asked = withTimeout(5_000) { session.state.first { it.pendingPrompt?.callId == "prompt-1" } }
                assertEquals("Name", asked.pendingPrompt?.title)
                assertTrue(rex.replies.isEmpty())
                session.replyPrompt("prompt-1", PromptReply.Text("Ada"))
                assertEquals("Ada", rex.reply("prompt-1").getJSONObject("result").getString("text"))
            }
        }
    }

    private fun perform(callId: String, url: String) = JSONObject()
        .put("call_id", callId).put("action", "client.url.open").put("args", JSONObject().put("url", url))
}

/** A Rex that welcomes at [revision], lists one Lua action, and records what the phone sends back. */
private class OpenSessionRex(private val revision: Int = ClientOpen.API_REVISION) : AutoCloseable {
    private val server = MockWebServer()
    val endpoint get() = Endpoint(server.hostName, server.port, plaintext = true)
    val hello = CompletableDeferred<JSONObject>()
    val keymaps = CopyOnWriteArrayList<JSONObject>()
    val replies = CopyOnWriteArrayList<JSONObject>()
    val hash = AtomicReference("hash-1")
    val actions = AtomicReference(
        JSONArray().put(JSONObject().put("name", "leaf_open").put("kind", "lua").put("title", "Leaf: Open Document…")),
    )
    private val control = CompletableDeferred<WebSocket>()
    private var seq = 10

    init {
        server.enqueue(
            MockResponse().withWebSocketUpgrade(listener()).setHeader("Sec-WebSocket-Protocol", "rex.control.v1"),
        )
        server.start()
    }

    /** Sends one of Rex's events; the sequence only grows, as Rex's does. */
    suspend fun send(type: String, payload: JSONObject) {
        val event = JSONObject().put("type", type).put("payload", payload)
        val sequence = synchronized(this) { ++seq }
        control.await().send(JSONObject().put("type", "event").put("seq", sequence).put("payload", event).toString())
    }

    /** The `client.reply` the phone sent for [callId]. */
    suspend fun reply(callId: String): JSONObject {
        withTimeout(5_000) { while (replies.none { it.optString("call_id") == callId }) delay(10) }
        return replies.first { it.optString("call_id") == callId }
    }

    private fun listener() = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
            control.complete(webSocket)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, reason)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val message = JSONObject(text)
            if (message.getString("type") == "hello") {
                hello.complete(message)
                webSocket.send(
                    JSONObject().put("type", "welcome").put("protocol", "rex.control.v1").put("api_revision", revision)
                        .put("limits", JSONObject().put("max_message_bytes", 1_048_576))
                        .put("client", JSONObject().put("id", "client:phone")).toString(),
                )
                return
            }
            val payload = message.optJSONObject("payload") ?: JSONObject()
            val response = JSONObject().put("type", "response").put("id", message.getString("id")).put("seq", 10)
            when (message.getString("method")) {
                "session.bootstrap" -> response.put(
                    "payload",
                    JSONObject(
                        """
                        {
                          "attach_all": { "sessions": [{ "session_id": "s1", "label": "work" }] },
                          "selected_session": {
                            "session": { "session_id": "s1", "label": "work" },
                            "view": {
                              "revision": 1,
                              "session_id": "s1",
                              "label": "work",
                              "active_window_id": "w1",
                              "windows": [{
                                "window_id": "w1",
                                "label": "shell",
                                "focused_block_id": "b1",
                                "layers": [{ "blocks": [{ "block_id": "b1", "label": "zsh" }] }]
                              }]
                            }
                          }
                        }
                        """.trimIndent(),
                    ),
                )
                "client.keymap" -> {
                    keymaps += payload
                    response.put(
                        "payload",
                        JSONObject().put("bindings", JSONArray()).put("diagnostics", JSONArray()).put("actions", actions.get())
                            .put("config", JSONObject().put("hash", hash.get()).put("instance_id", "inst-1")),
                    )
                }
                "client.reply" -> {
                    replies += payload
                    response.put("payload", JSONObject())
                }
                else -> response.put("payload", JSONObject())
            }
            webSocket.send(response.toString())
        }
    }

    override fun close() {
        server.shutdown()
    }
}
