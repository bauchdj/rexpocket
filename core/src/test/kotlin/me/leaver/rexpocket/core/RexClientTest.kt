package me.leaver.rexpocket.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.Proxy

class RexClientTest {
    @Test
    fun plainClientHasNoProxy() {
        assertNull(RexClient.defaultHttp().proxy)
    }

    @Test
    fun socksClientSendsTheHostnameToTheLocalInbound() {
        val proxy = RexClient.defaultHttp(10800).proxy
        assertEquals(Proxy.Type.SOCKS, proxy?.type())
        assertEquals("127.0.0.1", proxy?.address()?.let { (it as java.net.InetSocketAddress).address.hostAddress })
        assertEquals(10800, (proxy?.address() as java.net.InetSocketAddress).port)
    }

    /** `rex client ls` reads the version from the hello, so it has to be the build's own, not a constant. */
    @Test
    fun theHelloCarriesTheClientItWasGiven() = runBlocking {
        val hello = CompletableDeferred<JSONObject>()
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        hello.complete(JSONObject(text))
                    }

                    // Answer the client's close, or the server waits for this socket forever.
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, reason)
                    }
                }),
            )
            server.start()
            val client = RexClient(
                connectTimeoutMs = 5_000,
                client = ClientInfo(name = "RexPocket Next", version = "0.2.2"),
            )
            // No welcome comes back, so the connect keeps waiting while its hello is read.
            val connecting = launch {
                try {
                    client.connect(Endpoint(server.hostName, server.port, plaintext = true))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The closed client fails the connect; the test only needs the hello.
                }
            }
            try {
                val message = withTimeout(5_000) { hello.await() }
                assertEquals("hello", message.getString("type"))
                assertEquals("RexPocket Next", message.getJSONObject("client").getString("name"))
                assertEquals("0.2.2", message.getJSONObject("client").getString("version"))
            } finally {
                client.close()
                connecting.cancelAndJoin()
            }
        }
    }

    /**
     * What the server of a client sees when [end] ends it: the close code if a close frame came,
     * or null if the connection was cut without one.
     */
    private fun endedWith(end: (RexClient) -> Unit): Int? = runBlocking {
        val hello = CompletableDeferred<Unit>()
        // The close code of a frame that came, or null for a connection that was cut.
        val ended = CompletableDeferred<Int?>()

        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        hello.complete(Unit)
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        ended.complete(code)
                        webSocket.close(code, reason)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
                        ended.complete(null)
                    }
                }),
            )
            server.start()
            val client = RexClient(connectTimeoutMs = 5_000)
            val connecting = launch {
                try {
                    client.connect(Endpoint(server.hostName, server.port, plaintext = true))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The ended client fails the connect; the test only needs how it ended.
                }
            }
            try {
                withTimeout(5_000) { hello.await() }
                end(client)
                withTimeout(5_000) { ended.await() }
            } finally {
                client.close()
                connecting.cancelAndJoin()
            }
        }
    }

    /** Rex ends a client at once when its connection closes with a frame, and its panes go to the desk. */
    @Test
    fun closeSendsACloseFrame() {
        assertEquals(1000, endedWith { it.close() })
    }

    /** A connection that is cut leaves the client for a minute, for a hello with its reconnect token. */
    @Test
    fun dropSendsNoCloseFrame() {
        assertNull(endedWith { it.drop() })
    }
}
