package me.leaver.rexpocket.net

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.TailnetPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TailnetNodesTest {
    @Test
    fun aRegisteredBackendHasItsOwnNode() {
        val tailscale = NoNode()
        val nodes = TailnetNodes(listOf(TailnetEntry(TailnetBackend.Tailscale, tailscale)))
        assertSame(tailscale, nodes[TailnetBackend.Tailscale])
        assertEquals(listOf(TailnetBackend.Tailscale), nodes.registered)
        assertEquals(listOf(TailnetBackend.Tailscale), nodes.available)
        assertEquals(listOf<TailnetNode>(tailscale), nodes.all)
    }

    @Test
    fun aBackendThisBuildLacksIsRegisteredButNotOffered() {
        val tailscale = NoNode()
        val nodes = TailnetNodes(listOf(TailnetEntry(TailnetBackend.Tailscale, tailscale) { false }))
        assertEquals(listOf(TailnetBackend.Tailscale), nodes.registered)
        assertTrue(nodes.available.isEmpty())
        assertEquals(listOf<TailnetNode>(tailscale), nodes.all)
    }

    @Test
    fun everyBackendThisBuildCanRunIsOffered() {
        val tailscale = NoNode()
        val netbird = NoNode()
        val nodes = TailnetNodes(
            listOf(
                TailnetEntry(TailnetBackend.Tailscale, tailscale),
                TailnetEntry(TailnetBackend.Netbird, netbird),
            ),
        )
        assertEquals(listOf(TailnetBackend.Tailscale, TailnetBackend.Netbird), nodes.available)
        assertSame(netbird, nodes[TailnetBackend.Netbird])
        assertEquals(listOf<TailnetNode>(tailscale, netbird), nodes.all)
    }

    @Test
    fun aBackendWhoseLibraryIsMissingIsNotOffered() {
        val nodes = TailnetNodes(
            listOf(
                TailnetEntry(TailnetBackend.Tailscale, NoNode()),
                TailnetEntry(TailnetBackend.Netbird, NoNode()) { false },
            ),
        )
        assertEquals(listOf(TailnetBackend.Tailscale), nodes.available)
    }

    @Test(expected = IllegalArgumentException::class)
    fun tailscaleIsAlwaysRegistered() {
        TailnetNodes(emptyList())
    }

    @Test
    fun theBackendsAreInTheirOwnOrderWhateverTheRegistrationOrder() {
        val entries = TailnetBackend.entries.reversed().map { TailnetEntry(it, NoNode()) }
        assertEquals(TailnetBackend.entries.toList(), TailnetNodes(entries).registered)
    }

    @Test
    fun anUnregisteredBackendFallsBackToTailscale() {
        val tailscale = NoNode()
        val nodes = TailnetNodes(listOf(TailnetEntry(TailnetBackend.Tailscale, tailscale)))
        TailnetBackend.entries.forEach { assertSame(tailscale, nodes[it]) }
    }

    /** A node that does nothing: the registry only holds it. */
    private class NoNode : TailnetNode {
        override val status: StateFlow<TailscaleStatus> = MutableStateFlow(TailscaleStatus())
        override val proxyPort: Int = 0
        override fun knows(host: String): Boolean = false
        override suspend fun awaitPeer(host: String, timeoutMs: Long): Boolean = false
        override fun probePath(host: String): TailnetPath = TailnetPath.Unreachable("no node")
        override fun dialError(host: String): String? = null
        override fun resetNetwork(reason: String) = Unit
        override fun leave() = Unit
        override fun returned() = Unit
        override fun start(config: TailnetConfig): Int = 0
        override fun stop() = Unit
        override fun stopAsync() = Unit
    }
}
