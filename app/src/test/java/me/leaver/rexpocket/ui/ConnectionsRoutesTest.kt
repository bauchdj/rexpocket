package me.leaver.rexpocket.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import me.leaver.rexpocket.core.DialedSocketFactory
import me.leaver.rexpocket.core.DialedStream
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.ScriptedRex
import me.leaver.rexpocket.core.StreamDialer
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.data.SavedHost
import me.leaver.rexpocket.data.TailscaleSettings
import me.leaver.rexpocket.net.TailnetConfig
import me.leaver.rexpocket.net.TailnetEntry
import me.leaver.rexpocket.net.TailnetNode
import me.leaver.rexpocket.net.TailnetNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** The app must prepare alternate addresses with the node's transport, not just its SOCKS port. */
@RunWith(RobolectricTestRunner::class)
class ConnectionsRoutesTest {
    @Test
    fun anAlternateAddressConnectsThroughTheAddonsDialerWithoutAProxy() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("rexpocket", Context.MODE_PRIVATE).edit().clear().commit()
        val connections = Connections.of(app)
        try {
            ScriptedRex().use { rex ->
                val alternateHost = "route-only.netbird.cloud"
                val alternatePort = 7297
                val alternateKey = "ws://$alternateHost:$alternatePort"
                val dialed = CopyOnWriteArrayList<Pair<String, Int>>()
                val lifecycle = FakeTailnetNode()
                val node = object : TailnetNode by lifecycle {
                    override val proxyPort = 0
                    override val dialer = StreamDialer { host, port, timeoutMillis ->
                        check(host == alternateHost && port == alternatePort)
                        dialed += host to port
                        SocketStream(Socket().apply {
                            connect(InetSocketAddress(rex.endpoint.host, rex.endpoint.port), timeoutMillis)
                        })
                    }

                    override fun start(config: TailnetConfig): Int {
                        lifecycle.start(config)
                        return proxyPort
                    }
                }
                // Substitute only the node registry: ensureConnected, startRoutes, readyTailnetFor,
                // TailnetControl, HostDialer and the Rex protocol all run their production paths.
                ReflectionHelpers.setField(connections, "nodes", TailnetNodes(listOf(
                    TailnetEntry(TailnetBackend.Tailscale, FakeTailnetNode()),
                    TailnetEntry(TailnetBackend.NetbirdAddon, node),
                )))
                val settings = TailscaleSettings(enabled = true, backend = TailnetBackend.NetbirdAddon)
                connections.store.setTailscale(settings)
                connections.tailscale.value = settings
                val target = SavedHost(
                    id = "addon-route", label = "desk", host = "127.0.0.1",
                    port = ServerSocket(0).use { it.localPort }, plaintext = true,
                    fallbacks = listOf(alternateKey),
                )
                connections.store.upsert(target)
                val connection = connections.ensureConnected(target)
                try {
                    // PocketSession publishes the address label after prepare has returned, so this
                    // observes the RouteVia installed by readyTailnetFor, not the route before it.
                    await("the alternate address was not prepared") {
                        connection.session?.state?.value?.endpointLabel == "$alternateHost:$alternatePort"
                    }
                    assertEquals(0, node.proxyPort)
                    assertEquals(1, lifecycle.starts.get())
                    assertFalse(connection.route.value!!.main)
                    assertTrue(connection.route.value!!.viaTailnet)
                    assertTrue("the alternate route must use the add-on StreamDialer",
                        connection.dialer!!.http().socketFactory is DialedSocketFactory)

                    await("the alternate route did not become live and get remembered") {
                        connection.state.phase == Phase.Live &&
                            connections.store.lastRoute(target.id)?.first == alternateKey
                    }
                    assertNotNull(connection.state.clientId)
                    assertEquals(listOf(alternateHost to alternatePort), dialed.toList())
                    assertEquals(alternateKey, connection.route.value?.key)
                    assertEquals(alternateKey, connections.store.lastRoute(target.id)?.first)
                } finally {
                    connections.stop(target.id)
                    await("the route's session did not stop") { connection.sessionJob?.isCompleted != false }
                }
            }
        } finally {
            ReflectionHelpers.callInstanceMethod<Unit>(connections, "close")
        }
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            if (System.nanoTime() >= deadline) {
                assertTrue(message, condition())
                return
            }
            Thread.sleep(20)
        }
    }

    private class SocketStream(private val socket: Socket) : DialedStream {
        override val input = socket.getInputStream()
        override val output = socket.getOutputStream()
        override fun setReadTimeout(millis: Int) { socket.soTimeout = millis }
        override fun shutdownInput() = socket.shutdownInput()
        override fun shutdownOutput() = socket.shutdownOutput()
        override fun close() = socket.close()
    }
}
