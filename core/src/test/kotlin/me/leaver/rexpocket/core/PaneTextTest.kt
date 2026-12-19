package me.leaver.rexpocket.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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

class PaneTextTest {
    @Test
    fun aShortOutputIsTheFirstReplyAlone() {
        val methods = CopyOnWriteArrayList<String>()
        val args = CopyOnWriteArrayList<JSONObject>()
        withSession(text = "one\ntwo\n", methods, args) { session ->
            val out = session.paneText()
            assertEquals("one\ntwo\n", out.text)
            assertFalse(out.cut)
        }
        assertEquals(listOf("com.superlogical.terminal.format"), methods.toList())
        val asked = args.single()
        assertEquals("text", asked.getString("format"))
        assertTrue(asked.getBoolean("trim"))
        assertTrue(asked.getBoolean("unwrap"))
    }

    @Test
    fun aLongOutputComesWholeInParts() {
        val text = (1..20_000).joinToString("\n", postfix = "\n")
        val methods = CopyOnWriteArrayList<String>()
        withSession(text, methods) { session ->
            val out = session.paneText()
            assertTrue("more than one part of 48 KiB", text.toByteArray().size > 2 * 48 * 1024)
            assertEquals(text, out.text)
            assertFalse(out.cut)
        }
        assertTrue(methods.count { it == "com.superlogical.terminal.blob_read" } > 1)
    }

    @Test
    fun anOutputPastTheLimitKeepsItsNewestLinesFromTheStartOfALine() {
        // Six bytes a line, so a limit of 4 003 bytes starts a byte into a line, which is dropped.
        val text = (10_000..29_999).joinToString("\n", postfix = "\n")
        withSession(text) { session ->
            val out = session.paneText(maxBytes = 4_003)
            assertTrue(out.cut)
            assertTrue(out.text.toByteArray().size <= 4_003)
            assertTrue(out.text.endsWith("\n29998\n29999\n"))
            val first = out.text.lineSequence().first()
            assertTrue("it starts at the start of a line: $first", first.matches(Regex("\\d{5}")) && first.toInt() > 28_000)
        }
    }

    @Test
    fun aCutOnTheStartOfALineKeepsThatLine() {
        // Six bytes a line, so a limit of 4 002 bytes is exactly 667 lines.
        val text = (10_000..29_999).joinToString("\n", postfix = "\n")
        withSession(text) { session ->
            val out = session.paneText(maxBytes = 4_002)
            assertTrue(out.cut)
            assertEquals(4_002, out.text.toByteArray().size)
            assertTrue(out.text.startsWith("29333\n29334\n"))
            assertTrue(out.text.endsWith("\n29998\n29999\n"))
        }
    }

    @Test
    fun theDefaultLimitLeavesRoomInABinderTransaction() {
        val text = ("x".repeat(99) + "\n").repeat(MAX_TEXT_BYTES * 4 / 100)
        withSession(text) { session ->
            val out = session.paneText()
            assertTrue(out.cut)
            assertTrue(out.text.length <= MAX_TEXT_BYTES)
            // Parceled as UTF-16, well under the 1 MiB a transaction holds, shared with its others.
            assertTrue(out.text.length * 2 <= 256 * 1024)
        }
    }

    @Test
    fun aCutInTheMiddleOfACharacterDropsThatLine() {
        val text = "é".repeat(100_000) + "\nnewest\n"
        withSession(text) { session ->
            val out = session.paneText(maxBytes = 1_001)
            assertTrue(out.cut)
            assertEquals("newest\n", out.text)
        }
    }

    @Test
    fun aLastLineLongerThanTheLimitKeepsItsEnd() {
        val text = "é".repeat(100_000) + "\n"
        withSession(text) { session ->
            val out = session.paneText(maxBytes = 1_001)
            assertTrue(out.cut)
            assertEquals("é".repeat(500) + "\n", out.text)
        }
    }

    /**
     * A pane of [text], answered the way Rex does: `format` carries the first [PART] bytes and,
     * when there is more, the id and the size of what `blob_read` reads the rest from.
     */
    private fun withSession(
        text: String,
        methods: MutableList<String> = CopyOnWriteArrayList(),
        args: MutableList<JSONObject> = CopyOnWriteArrayList(),
        test: suspend (PocketSession) -> Unit,
    ) = runBlocking {
        val bytes = text.toByteArray()
        MockWebServer().use { server ->
            val listener = object : WebSocketListener() {
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, reason)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val message = JSONObject(text)
                    if (message.getString("type") == "hello") {
                        webSocket.send("""{"type":"welcome"}""")
                        return
                    }
                    val method = message.getString("method")
                    val ask = message.optJSONObject("payload")?.optJSONObject("args") ?: JSONObject()
                    val reply = JSONObject().put("type", "response").put("id", message.getString("id"))
                    when (method) {
                        "session.bootstrap" -> reply.put("payload", JSONObject("""{
                            "selected_session":{"view":{"session_id":"s","active_window_id":"w","windows":[
                              {"window_id":"w","focused_block_id":"b","layers":[{"blocks":[{"block_id":"b"}]}]}]}}
                        }"""))
                        "com.superlogical.terminal.format" -> {
                            methods += method
                            args += ask
                            val head = bytes.copyOf(minOf(bytes.size, PART))
                            val payload = JSONObject().put("content", String(head, Charsets.UTF_8))
                            if (bytes.size > PART) payload.put("id", 7).put("total", bytes.size)
                            reply.put("payload", payload)
                        }
                        "com.superlogical.terminal.blob_read" -> {
                            methods += method
                            val offset = ask.getInt("offset")
                            val end = minOf(bytes.size, offset + ask.getInt("max_bytes"))
                            reply.put(
                                "payload",
                                JSONObject().put("id", ask.getInt("id")).put("data", String(bytes.copyOfRange(offset, end), Charsets.UTF_8))
                                    .put("eof", end == bytes.size),
                            )
                        }
                        else -> reply.put("payload", JSONObject())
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
                    test(session)
                }
            } finally {
                session.stop()
                scope.cancel()
            }
        }
    }

    private companion object {
        const val PART = 48 * 1024
    }
}
