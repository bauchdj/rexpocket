package me.leaver.rexpocket.ui

import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.TailnetProfile
import me.leaver.rexpocket.data.SavedHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TailnetAccountsTest {
    private val first = TailnetProfile(TailnetBackend.Tailscale.storageKey, TailnetBackend.Tailscale, "Home")
    private val work = TailnetProfile("work", TailnetBackend.Tailscale, "Work")
    private val usage = TailnetUsage(accounts = listOf(first, work), account = first.id)

    private fun host(profile: String, viaTailscale: Boolean = true, label: String = "studio") =
        SavedHost("h", label, "studio.example", 7297, plaintext = false, viaTailscale = viaTailscale, tailnetProfile = profile)

    @Test fun `a host on another account is parked on it`() {
        assertEquals(work, usage.otherAccountOf(host("work")))
    }

    @Test fun `a host on the account in use, or on none, is not parked`() {
        assertNull(usage.otherAccountOf(host(first.id)))
        assertNull(usage.otherAccountOf(host("")))
    }

    @Test fun `a host that names an account that is gone follows the one in use`() {
        assertNull(usage.otherAccountOf(host("deleted")))
    }

    @Test fun `a host off the tailnet is never parked`() {
        assertNull(usage.otherAccountOf(host("work", viaTailscale = false)))
    }

    @Test fun `hosts are named by label, or by address without one`() {
        assertEquals("studio, studio.example", hostNames(listOf(host("work"), host("work", label = ""))))
    }

    @Test fun `a tailnet is told apart by its account once there are several`() {
        assertEquals("Tailscale", tailnetLabel("Tailscale", "Home", 1))
        assertEquals("Tailscale · Work", tailnetLabel("Tailscale", "Work", 2))
        assertEquals("Tailscale", tailnetLabel("Tailscale", "Tailscale", 2))
    }
}
