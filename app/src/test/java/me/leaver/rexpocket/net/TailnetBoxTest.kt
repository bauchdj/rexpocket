package me.leaver.rexpocket.net

import android.content.ContextWrapper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.TailnetPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.Authenticator
import java.net.InetAddress

class TailnetBoxTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun aNodeNameIsLowercaseLettersDigitsAndDashes() {
        assertEquals("my-pixel-8", sanitizeHostname("My Pixel 8"))
        assertEquals("phone-work", sanitizeHostname("phone_work"))
        assertEquals("pixel", sanitizeHostname("--pixel--"))
    }

    @Test
    fun aLongNodeNameIsCutTo63Characters() {
        val name = sanitizeHostname("a".repeat(100))
        assertEquals(63, name.length)
    }

    @Test
    fun aNameWithNothingUsableIsEmpty() {
        assertEquals("", sanitizeHostname("   "))
    }

    /**
     * The node rebinds its sockets for another network, interface or address set, not for every
     * link change Android reports (DNS servers, routes, the same addresses again).
     */
    @Test
    fun onlyARealLinkChangeResetsTheNode() {
        fun ip(s: String) = InetAddress.getByName(s)
        val v4 = ip("192.168.1.20") to 0
        val stable = ip("2001:db8::20") to 0
        val local = ip("fe80::20") to 0
        val links = LinkChanges()
        fun wifi(vararg more: Pair<InetAddress, Int>) = linkKey("net 100", "wlan0", listOf(v4, stable, local) + more)
        assertEquals("the network it started on", false, links.changed(wifi(ip("2001:db8::aaaa") to 0x01)))
        assertEquals("DNS or routes changed, addresses the same", false, links.changed(wifi(ip("2001:db8::aaaa") to 0x01)))
        assertEquals("a rotated privacy address", false, links.changed(wifi(ip("2001:db8::bbbb") to 0x01)))
        assertEquals("a new address", true, links.changed(wifi(ip("2001:db8::30") to 0)))
        assertEquals("mobile data", true, links.changed(linkKey("net 101", "rmnet_data0", listOf(ip("10.0.0.5") to 0))))
        assertEquals(false, links.changed(linkKey("net 101", "rmnet_data0", listOf(ip("10.0.0.5") to 0))))
    }

    @Test
    fun startingOpensTheNodeUnderACleanNameAndRegistersItsProxyLogin() {
        val box = FakeBox()
        val port = box.start(TailscaleConfig("", "My Pixel 8"))
        assertEquals(box.node.proxyPort, port)
        assertEquals(port, box.proxyPort)
        assertEquals(listOf("my-pixel-8"), box.hostnames)
        assertNotNull(proxyLogin(port))
        box.stop()
        assertEquals(0, box.proxyPort)
        assertNull(proxyLogin(port))
        assertTrue(box.node.closed)
    }

    @Test
    fun theSameConfigKeepsTheRunningNodeAndAnotherOneRestartsIt() {
        val box = FakeBox()
        val config = TailscaleConfig("", "pixel", "https://headscale.example.com")
        val port = box.start(config)
        assertEquals(port, box.start(config.copy()))
        assertEquals(1, box.opened.size)

        val first = box.node
        box.node = FakeNode(port = 41002)
        assertEquals(41002, box.start(config.copy(controlUrl = "")))
        assertEquals(2, box.opened.size)
        assertTrue("the old node is closed", first.closed)
        assertNull("the old node's login is forgotten", proxyLogin(port))
        box.stop()
    }

    @Test
    fun aNodeThatCannotOpenIsReportedWithTheBackendsWords() {
        val box = FakeBox().apply { failure = IllegalStateException("invalid auth key") }
        try {
            box.start(TailscaleConfig("tskey", "pixel"))
            fail("the start should have failed")
        } catch (e: TailnetException) {
            assertEquals("Tailscale: invalid auth key", e.message)
        }
        assertEquals(0, box.proxyPort)
    }

    @Test
    fun theStateReachesTheStatusAndThePeerMap(): Unit = runBlocking {
        val box = FakeBox()
        box.start(TailscaleConfig("", "pixel"))
        // The node's first word is read off its thread right after the start: Starting.
        withTimeout(5_000) { box.status.first { it.backendState == "Starting" } }
        assertFalse(box.knows("my-mac.tail1234.ts.net"))

        box.node.state = """{"backendState":"Running","tailnet":"example.com","peers":[
            {"dnsName":"my-mac.tail1234.ts.net","hostName":"my-mac","ips":["100.64.0.2"]}]}"""
        box.events.stateChanged()
        val status = withTimeout(5_000) { box.status.first { it.backendState == "Running" } }
        assertEquals("example.com", status.networkName)
        assertTrue(box.awaitPeer("my-mac.tail1234.ts.net", 1_000))
        assertTrue(box.knows("my-mac"))
        // An address is its own, with no netmap.
        assertTrue(box.knows("100.64.0.9"))

        box.stop()
        assertEquals("", box.status.value.backendState)
        assertFalse(box.knows("my-mac"))
    }

    @Test
    fun theStatusCarriesTheNodeItsDevicesAndWhatIsWrong(): Unit = runBlocking {
        val box = FakeBox()
        box.start(TailscaleConfig("", "pixel"))
        box.node.state = """{"backendState":"Running","tailnet":"example.com","self":"pixel.tail1234.ts.net",
            "selfInfo":{"dnsName":"pixel.tail1234.ts.net","hostName":"pixel","ips":["100.101.102.103"],"user":"me@example.com"},
            "health":["Some peers are advertising routes"],
            "peers":[{"dnsName":"my-mac.tail1234.ts.net","hostName":"my-mac","ips":["100.64.0.2"],"online":true,"link":"direct"}]}"""
        box.events.stateChanged()
        val status = withTimeout(5_000) { box.status.first { it.backendState == "Running" } }
        assertEquals("pixel", status.self?.name)
        assertEquals("me@example.com", status.self?.user)
        assertEquals(listOf("Some peers are advertising routes"), status.health)
        assertEquals(listOf("my-mac"), status.peers.map { it.name })
        assertTrue(status.peersKnown)
        box.stop()
        assertEquals(TailscaleStatus(), box.status.value)
    }

    @Test
    fun theDevicesAreNotKnownUntilTheNetworkToldTheNodeWhoItIs(): Unit = runBlocking {
        val box = FakeBox()
        box.start(TailscaleConfig("", "pixel"))
        box.node.state = """{"backendState":"Running","peers":[]}"""
        box.events.stateChanged()
        val status = withTimeout(5_000) { box.status.first { it.backendState == "Running" } }
        assertFalse(status.peersKnown)
        box.stop()
    }

    @Test
    fun aDialErrorIsAskedUnderTheNameAndUnderThePeersAddress() {
        val box = FakeBox()
        assertNull("no node, nothing dialed", box.dialError("my-mac"))
        box.start(TailscaleConfig("", "pixel"))
        box.node.state = """{"backendState":"Running","peers":[{"dnsName":"my-mac.tail1234.ts.net","hostName":"my-mac","ips":["100.64.0.2"]}]}"""
        box.events.stateChanged()
        assertTrue(box.awaitPeerBlocking("my-mac"))

        assertNull(box.dialError("my-mac"))
        box.node.dialErrors["my-mac"] = "lookup my-mac: no such host"
        assertEquals("lookup my-mac: no such host", box.dialError("my-mac"))
        // A name the node resolved first fails under the address.
        box.node.dialErrors.clear()
        box.node.dialErrors["100.64.0.2"] = "i/o timeout"
        assertEquals("i/o timeout", box.dialError("me@my-mac"))
        box.stop()
    }

    @Test
    fun aLoginLinkThatIsNotHttpsIsNotOffered(): Unit = runBlocking {
        val box = FakeBox()
        box.start(TailscaleConfig("", "pixel"))
        box.node.state = """{"backendState":"NeedsLogin","authUrl":"http://login.example/abc"}"""
        box.events.stateChanged()
        val status = withTimeout(5_000) { box.status.first { it.backendState == "NeedsLogin" } }
        assertEquals("", status.authUrl)
        assertTrue(status.loginLinkRejected)

        box.node.state = """{"backendState":"NeedsLogin","authUrl":"https://login.example/abc"}"""
        box.events.stateChanged()
        val offered = withTimeout(5_000) { box.status.first { it.authUrl.isNotEmpty() } }
        assertEquals("https://login.example/abc", offered.authUrl)
        assertFalse(offered.loginLinkRejected)
        box.stop()
    }

    @Test
    fun aPathIsProbedThroughTheNodeByThePeersAddress() {
        val box = FakeBox()
        assertEquals(TailnetPath.Unreachable("the node is not running"), box.probePath("my-mac"))
        box.start(TailscaleConfig("", "pixel"))
        assertEquals(TailnetPath.Unreachable("my-mac is not a peer of this tailnet"), box.probePath("my-mac"))

        box.node.ping = """{"latencyMs":4.5,"endpoint":"192.168.1.9:41641","error":""}"""
        assertEquals(TailnetPath.Direct("192.168.1.9:41641", 4.5), box.probePath("100.64.0.2"))
        assertEquals(listOf("100.64.0.2"), box.node.pinged.distinct())
        box.stop()
    }

    @Test
    fun aNetworkResetReachesTheNodeOnlyWhileItRuns() {
        val box = FakeBox()
        box.resetNetwork("test")
        assertEquals(0, box.node.resets)
        box.start(TailscaleConfig("", "pixel"))
        box.resetNetwork("test")
        assertEquals(1, box.node.resets)
        box.stop()
    }

    private fun TailnetBox.awaitPeerBlocking(host: String): Boolean = runBlocking { awaitPeer(host, 5_000) }

    private fun proxyLogin(port: Int) = Authenticator.requestPasswordAuthentication(
        "127.0.0.1", InetAddress.getByName("127.0.0.1"), port, "SOCKS5", "SOCKS authentication", null,
    )

    private class FakeNode(val port: Int = 41001) : RunningNode {
        @Volatile var state = """{"backendState":"Starting"}"""
        @Volatile var ping = """{"error":"no answer"}"""
        val pinged = mutableListOf<String>()
        val dialErrors = java.util.concurrent.ConcurrentHashMap<String, String>()
        @Volatile var resets = 0
        @Volatile var closed = false

        override val proxyPort: Int get() = port
        override val proxyPassword: String = "secret"
        override fun state(): String = state
        override fun ping(ip: String, timeoutMillis: Int): String = ping.also { pinged += ip }
        override fun dialError(host: String): String = dialErrors[host].orEmpty()
        override fun networkChanged() {
            resets++
        }

        override fun close() {
            closed = true
        }
    }

    @Test
    fun anAccountsLoginIsDeletedOnlyWhenItsNodeDoesNotRunOnIt() {
        val files = temp.newFolder()
        val box = FakeBox().apply { this.files = files }
        val first = File(files, "tailscale").apply { mkdirs() }
        val work = File(files, "tailscale-profiles/tailscale-work").apply { mkdirs() }
        File(first, "tailscaled.state").writeText("first")
        File(work, "tailscaled.state").writeText("work")
        box.start(TailscaleConfig("", "pixel", profile = "tailscale-work"))
        // The node runs on it: nothing is deleted.
        box.forgetProfile("tailscale-work")
        assertTrue(work.exists())
        // Another account's login goes while the node runs on.
        box.forgetProfile("tailscale")
        assertFalse(first.exists())
        assertTrue(work.exists())
        box.stop()
        box.forgetProfile("tailscale-work")
        assertFalse(work.exists())
    }

    @Test
    fun aNodeThatKeepsNoAccountsForgetsNothing() {
        val box = FakeBox()
        box.forgetProfile("tailscale-work")
    }

    @Test
    fun anotherAccountRestartsTheNodeEvenWithTheSameSettings() {
        val box = FakeBox()
        val port = box.start(TailscaleConfig("", "pixel"))
        assertEquals(port, box.start(TailscaleConfig("", "pixel")))
        assertEquals(1, box.opened.size)
        box.start(TailscaleConfig("", "pixel", profile = "tailscale-work"))
        assertEquals(2, box.opened.size)
    }

    /** A box over a fake node: no Go library, and a context with no system services. */
    private class FakeBox : TailnetBox(ContextWrapper(null), TailnetBackend.Tailscale) {
        var node = FakeNode()
        var failure: Exception? = null
        var files: File? = null
        val opened = mutableListOf<TailnetConfig>()
        val hostnames = mutableListOf<String>()
        lateinit var events: NodeEvents

        override fun open(config: TailnetConfig, hostname: String, events: NodeEvents): RunningNode {
            failure?.let { throw it }
            opened += config
            hostnames += hostname
            this.events = events
            return node
        }

        override fun failureMessage(e: Exception): String = "$name: ${e.message}"

        override fun profileDirectory(profile: String): File? = files?.let { tailnetProfileDirectory(it, profile) }
    }
}
