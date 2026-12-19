package me.leaver.rexpocket.data

import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.TailnetProfile
import me.leaver.rexpocket.core.TailnetProfiles
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The accounts are read by an app Android starts without a screen, and by the next version of the
 * app: the key and the shape of what is kept under it do not change.
 */
class TailnetProfileStoreTest {
    private val ts = TailnetBackend.Tailscale

    @Test
    fun theKeyIsTheOneAnInstalledAppWroteIt() {
        assertEquals("tailnet.profiles", TailnetProfileStore.KEY)
    }

    @Test
    fun accountsAreReadAsAnInstalledAppWroteThem() {
        val raw = """
            {
              "profiles": [
                {"id": "tailscale", "backend": "tailscale", "name": "Tailscale"},
                {"id": "tailscale-ab12cd34ef56", "backend": "tailscale", "name": "Work"}
              ],
              "active": {"tailscale": "tailscale-ab12cd34ef56"},
              "removedFirst": ["netbird"]
            }
        """.trimIndent()
        val read = decodeProfiles(raw)
        assertEquals(listOf("tailscale", "tailscale-ab12cd34ef56"), read.of(ts).map { it.id })
        assertEquals("Work", read.activeOf(ts).name)
        assertEquals(setOf(TailnetBackend.Netbird), read.removedFirst)
    }

    @Test
    fun whatIsWrittenIsReadBack() {
        val profiles = TailnetProfiles()
            .add(TailnetProfile("tailscale-w", ts, "Work"))
            .activate("tailscale-w")
            .add(TailnetProfile("tailscale-h", ts, "Home"))
            .activate("tailscale")
            .remove("tailscale-w")
        assertEquals(profiles, decodeProfiles(encodeProfiles(profiles)))
        val first = TailnetProfiles().add(TailnetProfile("tailscale-w", ts, "Work")).activate("tailscale-w").remove("tailscale")
        assertTrue(ts in first.removedFirst)
        assertEquals(first, decodeProfiles(encodeProfiles(first)))
    }

    @Test
    fun theRemovedFirstAccountIsWrittenOnlyWhenThereIsOne() {
        assertFalse(JSONObject(encodeProfiles(TailnetProfiles())).has("removedFirst"))
        val removed = TailnetProfiles(removedFirst = setOf(TailnetBackend.Tailscale, TailnetBackend.Netbird))
        val written = JSONObject(encodeProfiles(removed)).getJSONArray("removedFirst")
        assertEquals(listOf("netbird", "tailscale"), (0 until written.length()).map { written.getString(it) })
    }

    @Test
    fun nothingKeptOrAnythingUnreadableIsOnlyTheFirstAccount() {
        for (raw in listOf(null, "", "not json", "{}")) {
            val read = decodeProfiles(raw)
            assertEquals(raw, listOf("tailscale"), read.of(ts).map { it.id })
            assertEquals(raw, "tailscale", read.activeOf(ts).id)
        }
        // An entry without an id is skipped.
        val read = decodeProfiles("""{"profiles": [{"backend": "tailscale", "name": "No id"}]}""")
        assertEquals(listOf("tailscale"), read.of(ts).map { it.id })
    }
}
