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
        // A host with the defaults has no entry, whatever else its record holds.
        assertEquals(setOf("let-go", "always"), hosts.hosts.keys)
        assertEquals(BackgroundHosts(), decodeBackground(null))
        assertEquals(BackgroundHosts(), decodeBackground("not json"))
    }

    @Test
    fun savingChoicesLeavesWhatElseAHostsRecordHolds() {
        val raw = """{"silent": {"stay": true, "always": false, "notify": false, "muted": ["w1"]}, "gone": {"stay": false}}"""
        val next = encodeBackground(raw, BackgroundHosts().with("silent", HostBackground(always = true)).with("new", HostBackground(stay = false)))
        val saved = JSONObject(next)
        val silent = saved.getJSONObject("silent")
        assertTrue(silent.getBoolean("always"))
        assertFalse(silent.getBoolean("notify"))
        assertEquals("w1", silent.getJSONArray("muted").getString(0))
        assertFalse(saved.getJSONObject("new").getBoolean("stay"))
        // Back to the defaults: the entry goes, and an entry that held only choices goes with it.
        assertFalse(saved.has("gone"))
        val reset = JSONObject(encodeBackground(next, BackgroundHosts()))
        assertEquals(setOf("silent"), reset.keys().asSequence().toSet())
        assertFalse(reset.getJSONObject("silent").has("always"))
        assertEquals(BackgroundHosts(), decodeBackground(reset.toString()))
    }
}
