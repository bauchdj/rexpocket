package me.leaver.rexpocket.core

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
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

    /** Serves streams that answer each HELLO with [answer], and checks the stream ends on the first. */
    private fun endsAtOnce(answer: (WebSocket) -> Unit) = runBlocking {
        val hellos = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path == "/api/data") {
                    MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                            hellos.incrementAndGet()
                            answer(webSocket)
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
        val endpoint = Endpoint(server.hostName, server.port, plaintext = true)
        val tickets = AtomicInteger()
        val traced = CopyOnWriteArrayList<String>()
        val stream = TerminalStream({ endpoint }, { RexClient.defaultHttp() }, { traced += it }) {
            tickets.incrementAndGet()
            Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16) { (it + 1).toByte() })
        }
        // Long enough for every retry the stream allows, so a stream that retries is counted, not cut off.
        val ended = withTimeout(15_000) {
            try {
                stream.feeds().collect { }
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
}
