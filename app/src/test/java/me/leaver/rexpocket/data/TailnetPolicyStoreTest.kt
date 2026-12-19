package me.leaver.rexpocket.data

import me.leaver.rexpocket.core.BackgroundKeep
import me.leaver.rexpocket.core.TailnetPolicies
import me.leaver.rexpocket.core.TailnetPolicy
import me.leaver.rexpocket.core.TailnetUse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tailnets' choices are read by an app Android starts without a screen, and by the next version
 * of the app: the key and the shape of what is kept under it do not change.
 */
class TailnetPolicyStoreTest {
    @Test
    fun theKeyIsTheOneAnInstalledAppWroteIt() {
        assertEquals("tailnet.policies", TailnetPolicyStore.KEY)
    }

    @Test
    fun choicesAreReadAsAnInstalledAppWroteThem() {
        val raw = """
            {
              "policies": {
                "tailscale": {"use": "needed", "lingerMs": 900000, "keep": "always", "notify": false},
                "netbird": {"use": "open", "lingerMs": null, "keep": "off", "notify": true}
              },
              "off": ["netbird"]
            }
        """.trimIndent()
        val read = decodePolicies(raw)
        assertEquals(TailnetPolicy(TailnetUse.WhenNeeded, 15 * 60_000L, BackgroundKeep.Always, notify = false), read.of("tailscale"))
        assertEquals(TailnetPolicy(TailnetUse.WhileOpen, null, BackgroundKeep.Off), read.of("netbird"))
        assertTrue(read.isOff("netbird"))
        assertFalse(read.isOff("tailscale"))
    }

    @Test
    fun whatIsWrittenIsReadBack() {
        val policies = TailnetPolicies()
            .with("tailscale", TailnetPolicy(use = TailnetUse.WhenNeeded, lingerMs = null, keep = BackgroundKeep.Always))
            .switched("tailscale", on = false)
        assertEquals(policies, decodePolicies(encodePolicies(policies)))
    }

    @Test
    fun nothingKeptAnythingUnreadableOrUnknownIsTheDefaults() {
        assertEquals(TailnetPolicies(), decodePolicies(null))
        assertEquals(TailnetPolicies(), decodePolicies("not json"))
        // A value this build does not know falls back to the default.
        val read = decodePolicies("""{"policies": {"tailscale": {"use": "sometimes", "lingerMs": 300000, "keep": "later"}}}""")
        assertEquals(TailnetPolicy(), read.of("tailscale"))
    }
}
