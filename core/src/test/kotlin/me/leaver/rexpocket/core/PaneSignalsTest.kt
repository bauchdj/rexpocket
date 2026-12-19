package me.leaver.rexpocket.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * What a notification is made of and what its actions send: a program's bell and desktop
 * notifications (OSC 9, OSC 777) reach the phone from a pane it is not showing, and a reply or an
 * interrupt reaches the pane it names.
 */
class PaneSignalsTest {
    private class Rex(val requests: CopyOnWriteArrayList<JSONObject>, private val socket: () -> WebSocket) {
        /** A block event Rex sends: the program in [block] of session `s` did [name], with [payload]. */
        fun blockEvent(block: String, name: String, payload: JSONObject? = null) {
            val event = JSONObject().put("block_id", block).put("name", name).apply { payload?.let { put("payload", it) } }
            socket().send(
                JSONObject().put("type", "event").put(
                    "payload",
                    JSONObject().put("type", "session_event").put(
                        "payload",
                        JSONObject().put("session_id", "s").put("event", JSONObject().put("type", "block_event").put("payload", event)),
                    ),
                ).toString(),
            )
        }

        fun requests(method: String) = requests.filter { it.getString("method") == method }.map { it.getJSONObject("payload") }
    }

    @Test
    fun aBellReachesThePhoneFromAnyPane() = withPhone { rex, session ->
        coroutineScope {
            val signal = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(10_000) { session.signals.first() } }
            // Rex sends a bell with an empty payload.
            rex.blockEvent("other", "bell")
            assertEquals(PaneSignal.Bell("s", "other"), signal.await())
        }
    }

    @Test
    fun desktopNotificationsCarryTheirTitleAndBody() = withPhone { rex, session ->
        coroutineScope {
            // OSC 9 has no title, which Rex sends as "".
            val first = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(10_000) { session.signals.first() } }
            rex.blockEvent("other", "desktop_notification", JSONObject().put("title", "").put("body", "build finished"))
            assertEquals(PaneSignal.Note("s", "other", "", "build finished"), first.await())

            val second = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(10_000) { session.signals.first() } }
            rex.blockEvent("other", "desktop_notification", JSONObject().put("title", "Agent").put("body", "needs input"))
            assertEquals(PaneSignal.Note("s", "other", "Agent", "needs input"), second.await())
        }
    }

    @Test
    fun aProgressBarIsNotANotification() = withPhone { rex, session ->
        coroutineScope {
            val signal = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(10_000) { session.signals.first() } }
            // OSC 9;4 shares OSC 9's number: in every state, it is a bar, never a message.
            for (bar in listOf("4;1;42", "4;3", "4;0")) {
                rex.blockEvent("other", "desktop_notification", JSONObject().put("title", "").put("body", bar))
            }
            rex.blockEvent("other", "bell")
            assertEquals(PaneSignal.Bell("s", "other"), signal.await())
        }
    }

    @Test
    fun aReplyIsPastedAndEnteredInTheNamedPane() = withPhone { rex, session ->
        assertTrue(session.replyTo("s", "other", "yes"))
        val pastes = rex.requests("block.event")
        assertEquals(1, pastes.size)
        assertEquals("other", pastes[0].getString("block_id"))
        assertEquals("yes", pastes[0].getJSONObject("event").getJSONObject("payload").getString("text"))
        val keys = rex.requests("client.key")
        assertEquals(1, keys.size)
        assertEquals("s", keys[0].getString("session_id"))
        assertEquals("other", keys[0].getString("block_id"))
        assertEquals("enter", keys[0].getJSONObject("key").getString("key"))
    }

    @Test
    fun anInterruptIsControlCInTheNamedPane() = withPhone { rex, session ->
        assertTrue(session.interrupt("s", "other"))
        val key = rex.requests("client.key").single()
        assertEquals("other", key.getString("block_id"))
        assertEquals("key_c", key.getJSONObject("key").getString("key"))
        assertEquals("ctrl", key.getJSONObject("key").getString("mods"))
        assertEquals("c", key.getJSONObject("key").getString("text"))
    }

    @Test
    fun anActionWithNoConnectionIsNotSent() = runBlocking {
        // A session that never connected has nothing to send to.
        val session = PocketSession(Endpoint("127.0.0.1", 1, plaintext = true))
        assertFalse(session.replyTo("s", "other", "yes"))
        assertFalse(session.interrupt("s", "other"))
    }

    private fun withPhone(test: suspend (Rex, PocketSession) -> Unit) = runBlocking {
        MockWebServer().use { server ->
            val requests = CopyOnWriteArrayList<JSONObject>()
            var socket: WebSocket? = null
            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                    socket = webSocket
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, reason)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val message = JSONObject(text)
                    if (message.getString("type") == "hello") {
                        webSocket.send("""{"type":"welcome","limits":{"max_message_bytes":1048576}}""")
                        return
                    }
                    requests += message
                    val reply = JSONObject().put("type", "response").put("id", message.getString("id"))
                    if (message.getString("method") == "session.bootstrap") {
                        reply.put("payload", JSONObject("""{
                            "attach_all":{"sessions":[{"session_id":"s","label":"s"}]},
                            "selected_session":{"view":{"session_id":"s","active_window_id":"w","windows":[
                              {"window_id":"w","focused_block_id":"b","layers":[{"blocks":[{"block_id":"b"},{"block_id":"other"}]}]}]}}
                        }"""))
                    }
                    webSocket.send(reply.toString())
                }
            }
            server.enqueue(MockResponse().withWebSocketUpgrade(listener).setHeader("Sec-WebSocket-Protocol", "rex.control.v1"))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val session = PocketSession(Endpoint(server.hostName, server.port, plaintext = true))
            try {
                withTimeout(15_000) {
                    session.start(scope)
                    session.awaitReady()
                    session.state.first { st -> st.sessions.any { it.id == "s" } }
                    test(Rex(requests) { checkNotNull(socket) }, session)
                }
            } finally {
                session.stop()
                scope.cancel()
            }
        }
    }
}
