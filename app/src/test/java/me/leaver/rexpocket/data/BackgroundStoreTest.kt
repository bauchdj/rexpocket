package me.leaver.rexpocket.data

import me.leaver.rexpocket.core.BackgroundHosts
import me.leaver.rexpocket.core.HostBackground
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Each host's background choices are read by an app Android starts without a screen, and by the
 * next version of the app: the key and the shape of what is kept under it do not change.
 */
class BackgroundStoreTest {
    @Test
    fun theKeyIsTheOneAnInstalledAppWroteIt() {
        assertEquals("background.hosts", BackgroundStore.KEY_BACKGROUND)
    }

    @Test
    fun aHostsChoicesAreReadAsAnInstalledAppWroteThem() {
        val raw = """
            {
              "kept": {"stay": true, "always": false, "notify": true, "events": {}},
              "let-go": {"stay": false, "always": false, "notify": true, "events": {}},
              "always": {"stay": true, "always": true, "notify": true, "events": {}},
              "silent": {"stay": true, "always": false, "notify": false, "events": {"Bell": true}, "muted": ["w1"]}
            }
        """.trimIndent()
        val hosts = decodeBackground(raw)
        assertEquals(HostBackground(stay = false), hosts.of("let-go"))
        assertEquals(HostBackground(always = true), hosts.of("always"))
        assertEquals(HostBackground(muted = setOf("w1")), hosts.of("silent"))
        // A host with the defaults has no entry, whatever else its record holds.
        assertEquals(setOf("let-go", "always", "silent"), hosts.hosts.keys)
        assertEquals(BackgroundHosts(), decodeBackground(null))
        assertEquals(BackgroundHosts(), decodeBackground("not json"))
    }

    @Test
    fun savingChoicesLeavesWhatElseAHostsRecordHolds() {
        val raw = """{"silent": {"stay": true, "always": false, "notify": false, "events": {"Bell": true}, "muted": ["w1"]}, "gone": {"stay": false}}"""
        val next = encodeBackground(raw, BackgroundHosts().with("silent", HostBackground(always = true, muted = setOf("w1", "w2"))).with("new", HostBackground(stay = false)))
        val saved = JSONObject(next)
        val silent = saved.getJSONObject("silent")
        assertTrue(silent.getBoolean("always"))
        assertFalse(silent.getBoolean("notify"))
        assertTrue(silent.getJSONObject("events").getBoolean("Bell"))
        assertFalse(saved.getJSONObject("new").getBoolean("stay"))
        // Back to the defaults: the entry goes, and an entry that held only choices goes with it.
        assertFalse(saved.has("gone"))
        val reset = JSONObject(encodeBackground(next, BackgroundHosts()))
        assertEquals(setOf("silent"), reset.keys().asSequence().toSet())
        assertFalse(reset.getJSONObject("silent").has("always"))
        assertFalse(reset.getJSONObject("silent").has("muted"))
        assertTrue(reset.getJSONObject("silent").getJSONObject("events").getBoolean("Bell"))
        assertEquals(BackgroundHosts(), decodeBackground(reset.toString()))
    }

    @Test
    fun mutedTabsAreKeptInTheOrderTheyWereMuted() {
        val muted = HostBackground().withMuted("w2", true).withMuted("w1", true)
        val raw = encodeBackground(null, BackgroundHosts().with("a", muted))
        val tabs = JSONObject(raw).getJSONObject("a").getJSONArray("muted")
        assertEquals(listOf("w2", "w1"), (0 until tabs.length()).map(tabs::getString))
        assertEquals(listOf("w2", "w1"), decodeBackground(raw).of("a").muted.toList())
        // Unmuting the last one leaves nothing of the host.
        val unmuted = BackgroundHosts().with("a", muted.withMuted("w2", false).withMuted("w1", false))
        assertEquals("{}", encodeBackground(raw, unmuted))
    }
}
