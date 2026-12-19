package me.leaver.rexpocket.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NetbirdConfigTest {
    private val config = NetbirdConfig(setupKey = "KEY", hostname = "pixel", managementUrl = "")

    @Test
    fun theSetupKeyThatJoinedIsNotAReasonToRestartTheNode() {
        assertTrue(config.sameNode(config.copy(setupKey = "")))
        assertTrue(config.sameNode(config.copy(setupKey = "ANOTHER")))
    }

    @Test
    fun anotherNameOrManagementServerIsAnotherNode() {
        assertFalse(config.sameNode(config.copy(hostname = "tablet")))
        assertFalse(config.sameNode(config.copy(managementUrl = "https://netbird.example.com")))
    }

    @Test
    fun aTailscaleConfigIsNotTheSameNode() {
        assertFalse(config.sameNode(TailscaleConfig(authKey = "", hostname = "pixel")))
        assertFalse(TailscaleConfig(authKey = "", hostname = "pixel").sameNode(config))
    }

    /** An installed app finds its join again only while each node's state stays in its own directory. */
    @Test
    fun eachNodeKeepsItsStateWhereTheBuildThatJoinedItDid() {
        val files = File("files")
        assertEquals(File(files, "netbird"), netbirdStateDirectory(files))
        assertEquals(File(files, "tailscale"), tailnetStateDirectory(files, ""))
    }
}
