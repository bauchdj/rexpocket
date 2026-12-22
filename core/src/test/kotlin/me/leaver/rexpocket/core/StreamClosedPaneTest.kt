package me.leaver.rexpocket.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.internal.ws.RealWebSocket
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * A pane that closes while its stream is still opening: Rex ends the stream with 4000 before its
 * WELCOME, or refuses the HELLO as closed. Either says connecting again cannot help, so the stream
 * ends there, as it does when the close comes after the WELCOME. Retried instead, it asked for a
 * new ticket each time, for a pane that was gone; against a fake Rex that still issued one, the
 * next stream opened and never ended, and the closed pane's watch went on
 * (`CloseOwnedPaneTest.closingOwnedPaneWithBlockClosedEventTakesNextPaneWithoutStaleDisown`,
 * rex-real run 51110934613 and rex-preview run 51151799298).
 */
class StreamClosedPaneTest {
    private val server = MockWebServer()
    private val tickets = AtomicInteger()
    private val traced = CopyOnWriteArrayList<String>()

    @After
    fun stop() {
        server.shutdown()
    }

    @Test
    fun aStreamClosedWith4000BeforeItsWelcomeEndsAtOnce() = endsAtOnce { socket ->
        socket.close(4000, "block closed")
    }

    @Test
    fun aHelloRefusedAsClosedEndsAtOnce() = endsAtOnce { socket ->
        socket.send(byteArrayOf(0x82.toByte(), 0x03).toByteString())
    }

    /**
     * A RESUME is refused with the same 0x03 when Rex no longer holds the stream, on a pane that is
     * still open (Rex 0.1.0-preview.22: a token it does not know, or fewer bytes counted than it
     * sent; see ScriptedRex). That stream starts over with a HELLO and a new ticket.
     */
    @Test
    fun aResumeRefusedAsClosedStartsOverWithAHello() = runBlocking {
        val handshakes = CopyOnWriteArrayList<Int>()
        val sockets = CopyOnWriteArrayList<WebSocket>()
        serve { socket, handshake ->
            sockets += socket
            handshakes += handshake[0].toInt() and 0xff
            when (handshakes.size) {
                1 -> {
                    socket.send(welcome())
                    socket.send("first ".encodeUtf8())
                }
                2 -> socket.send(byteArrayOf(0x82.toByte(), 0x03).toByteString())
                else -> {
                    socket.send(welcome())
                    socket.send("again".encodeUtf8())
                }
            }
        }
        val seen = StringBuilder()
        val dropped = AtomicBoolean()
        withTimeout(15_000) {
            stream().feeds().first { feed ->
                if (feed is TerminalFeed.Output) seen.append(feed.bytes.toString(Charsets.UTF_8))
                // The phone has the first bytes: its network goes, with no close, so it resumes.
                if ("first" in seen && dropped.compareAndSet(false, true)) sever(sockets.first())
                "again" in seen
            }
        }
        assertEquals("handshakes: " + traced.joinToString(" | "), listOf(0x01, 0x02, 0x01), handshakes)
        assertEquals("tickets asked for", 2, tickets.get())
    }

    /** Serves streams that answer each HELLO with [answer], and checks the stream ends on the first. */
    private fun endsAtOnce(answer: (WebSocket) -> Unit) = runBlocking {
        val hellos = AtomicInteger()
        serve { socket, _ ->
            hellos.incrementAndGet()
            answer(socket)
        }
        // Long enough for every retry the stream allows, so a stream that retries is counted, not cut off.
        val ended = withTimeout(15_000) {
            try {
                stream().feeds().collect { }
                null
            } catch (e: DroppedStream) {
                e
            }
        }
        if (ended == null) fail("the stream ended without saying why: " + traced.joinToString(" | "))
        assertTrue("the stream did not end as a closed pane: ${ended!!.message}", ended.fatal)
        assertEquals("tickets asked for: " + traced.joinToString(" | "), 1, tickets.get())
        assertEquals("HELLOs sent", 1, hellos.get())
    }

    /** Rex's data endpoint, answering each connection's handshake (its first message) with [answer]. */
    private fun serve(answer: (WebSocket, ByteArray) -> Unit) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path == "/api/data") {
                    MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                            answer(webSocket, bytes.toByteArray())
                        }

                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(code, reason)
                        }
                    })
                } else {
                    MockResponse().setResponseCode(404)
                }
        }
        server.start()
    }

    private fun stream(): TerminalStream {
        val endpoint = Endpoint(server.hostName, server.port, plaintext = true)
        return TerminalStream({ endpoint }, { RexClient.defaultHttp() }, { traced += it }) {
            tickets.incrementAndGet()
            Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16) { (it + 1).toByte() })
        }
    }

    /**
     * The connection goes without a close frame, as ScriptedRex severs one: a server-side socket
     * has no call to cancel, so its source is closed under it.
     */
    private fun sever(socket: WebSocket) {
        val field = socket.javaClass.getDeclaredField("streams").apply { isAccessible = true }
        (field.get(socket) as RealWebSocket.Streams).source.close()
    }

    /** A WELCOME: its op, a 16-byte resume token, three zero bytes, Rex's keep in ms and the nonce, little-endian. */
    private fun welcome(): ByteString {
        val out = ByteArray(32)
        out[0] = 0x81.toByte()
        for (i in 1..16) out[i] = (0x40 + i).toByte()
        val keepMs = 60_000L
        for (i in 0 until 4) out[20 + i] = ((keepMs ushr (8 * i)) and 0xff).toByte()
        out[24] = 7
        return out.toByteString()
    }
}
