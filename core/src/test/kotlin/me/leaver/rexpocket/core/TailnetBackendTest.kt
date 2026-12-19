package me.leaver.rexpocket.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TailnetBackendTest {
    @Test
    fun theStoredNameReadsBackToItsBackend() {
        for (backend in TailnetBackend.entries) {
            assertEquals(backend, TailnetBackend.fromStorage(backend.storageKey))
        }
    }

    @Test
    fun anUnknownOrMissingNameIsTailscale() {
        // Tailscale is the backend the app shipped with, so a settings file from before backends reads as it.
        assertEquals(TailnetBackend.Tailscale, TailnetBackend.fromStorage(null))
        assertEquals(TailnetBackend.Tailscale, TailnetBackend.fromStorage(""))
        assertEquals(TailnetBackend.Tailscale, TailnetBackend.fromStorage("wireguard"))
    }

    @Test
    fun aBackendThatSignsInShowsTheSignInStep() {
        assertEquals(true, TailnetBackend.Tailscale.signsIn)
        // Netbird joins with a setup key from its dashboard, not through a login link.
        assertEquals(false, TailnetBackend.Netbird.signsIn)
        assertEquals(false, TailnetBackend.NetbirdAddon.signsIn)
    }

    @Test
    fun theStepsRunFromStartToConnectWithSignInOnlyWhereTheBackendHasOne() {
        for (backend in TailnetBackend.entries) {
            assertEquals(backend.signsIn, TailnetStep.SignIn in tailnetSteps(backend))
            assertEquals(TailnetStep.Start, tailnetSteps(backend).first())
            assertEquals(TailnetStep.Connect, tailnetSteps(backend).last())
        }
    }

    @Test
    fun everyBackendHasItsOwnNameAndStorageKey() {
        assertEquals(TailnetBackend.entries.size, TailnetBackend.entries.map { it.displayName }.toSet().size)
        assertEquals(TailnetBackend.entries.size, TailnetBackend.entries.map { it.storageKey }.toSet().size)
        assertEquals("Tailscale", TailnetBackend.Tailscale.displayName)
        assertEquals("Netbird", TailnetBackend.Netbird.displayName)
        assertEquals("Netbird (add-on)", TailnetBackend.NetbirdAddon.displayName)
    }

    /** An installed app finds its join again only while these stay as they were stored. */
    @Test
    fun theStoredNamesAreThoseOfTheBuildsThatShippedThem() {
        assertEquals("tailscale", TailnetBackend.Tailscale.storageKey)
        assertEquals("netbird", TailnetBackend.Netbird.storageKey)
        assertEquals(TailnetBackend.Netbird, TailnetBackend.fromStorage("netbird"))
        assertEquals("netbird-addon", TailnetBackend.NetbirdAddon.storageKey)
        assertEquals(TailnetBackend.NetbirdAddon, TailnetBackend.fromStorage("netbird-addon"))
    }
}
