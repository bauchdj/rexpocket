package me.leaver.rexpocket.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rex takes a message of at most its welcome's `max_message_bytes` (1 MiB) and ends the whole
 * connection on a larger one (1009, "read limited at 1048577 bytes"). A big paste - a log shared
 * into the app, a clipboard of output - took every pane of the host down with it and was lost. It
 * now goes in pieces that fit, in order, on the same connection.
 */
class LargePasteTest {
    /** Lines of a log, 2.5 MB in all: more than two of Rex's messages. */
    private val log = (0 until 25_000).joinToString("") { "line %05d ".format(it) + "x".repeat(88) + "\n" }

    @Test
    fun aPasteLargerThanOneMessageArrivesWholeOnTheSameConnection() = runBlocking {
        val rex = ScriptedRex()
        val desk = Desk(rex.endpoint)
        val phone = PocketSession(rex.endpoint)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            desk.connect()
            val (sid, tabs) = desk.newSession(tabs = 1)
            val block = tabs.first().second
            phone.start(scope, preferredSessionId = sid)
            withTimeout(15_000) { phone.awaitReady() }
            val client = phone.state.value.clientId

            withTimeout(60_000) { phone.paste(log) }

            val got = { rex.pastes.filter { it.first == block }.joinToString("") { it.second } }
            withTimeoutOrNull(10_000) { while (got().length < log.length) delay(50) }
            assertTrue("the paste came whole and in order", got() == log)
            assertEquals("the connection the paste went on", client, phone.state.value.clientId)
            assertEquals(Phase.Live, phone.state.value.phase)
            assertTrue("a resumed connection means it dropped", !phone.state.value.resumed)
        } finally {
            phone.stop()
            scope.cancel()
            desk.close()
            rex.close()
        }
    }

    @Test
    fun piecesFitAndJoinBackToTheText() {
        val text = "é\"\\/\u0001😀\n".repeat(40_000) + "end"
        val pieces = requestPieces(text, MIN_MESSAGE_BYTES)
        assertEquals(text, pieces.joinToString(""))
        assertTrue(pieces.size > 1)
        for (p in pieces) {
            val request = JSONObject().put("type", "request").put("id", "123456789").put("method", "block.event")
                .put(
                    "payload",
                    JSONObject().put("session_id", "session:" + "0".repeat(36)).put("block_id", "block:" + "0".repeat(36))
                        .put("event", JSONObject().put("type", "paste").put("payload", JSONObject().put("text", p))),
                )
            val size = request.toString().toByteArray().size
            assertTrue("a piece's request is $size bytes", size <= MIN_MESSAGE_BYTES)
            assertTrue("a piece ends inside a surrogate pair", !Character.isHighSurrogate(p.last()))
        }
        assertEquals(listOf("small"), requestPieces("small", MIN_MESSAGE_BYTES))
    }

    /** Any request too large for one message fails by itself, before it is sent; the connection stays. */
    @Test
    fun aRequestTooLargeFailsAloneAndTheConnectionStays() = runBlocking {
        ScriptedRex().use { rex ->
            val client = RexClient()
            client.connect(rex.endpoint)
            val refused = runCatching {
                client.call("session.list", JSONObject().put("filler", "x".repeat(ScriptedRex.MAX_MESSAGE_BYTES)))
            }.exceptionOrNull()
            assertEquals("too_large", (refused as? RexCallException)?.code)
            client.call("session.list")
            client.close()
        }
    }
}
