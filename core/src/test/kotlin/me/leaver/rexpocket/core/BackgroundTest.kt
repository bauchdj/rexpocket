package me.leaver.rexpocket.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Background mode's choices: which hosts connect at launch and after Android restarted the app
 * without a screen, and which are let go while the app is away.
 */
class BackgroundTest {
    private val saved = listOf("a", "b", "c", "d")

    @Test
    fun aRestartWithoutAScreenConnectsTheKeptHostsAndTheAlwaysConnected() {
        val bg = BackgroundHosts()
            .with("b", HostBackground(stay = false))
            .with("c", HostBackground(always = true))
        // a and b were connected at exit; c is always connected; d was never connected.
        assertEquals(listOf("a", "c"), bg.inBackground(on = true, connected = listOf("a", "b"), saved = saved))
        // Background mode off: nothing connects without a screen.
        assertEquals(emptyList<String>(), bg.inBackground(on = false, connected = listOf("a", "b"), saved = saved))
    }

    @Test
    fun aHostDeletedSinceIsNotConnected() {
        val bg = BackgroundHosts().with("gone", HostBackground(always = true))
        assertEquals(listOf("a"), bg.inBackground(on = true, connected = listOf("a", "gone"), saved = saved))
        assertEquals(listOf("a"), bg.atLaunch(last = "gone", connected = listOf("a"), saved = saved))
        assertTrue(bg.keep(saved).hosts.isEmpty())
    }

    @Test
    fun launchConnectsTheLastHostFirstThenTheConnectedThenTheAlwaysConnected() {
        val bg = BackgroundHosts().with("d", HostBackground(always = true)).with("b", HostBackground(stay = false))
        // b is not kept in the background, but it was connected at exit: a launch brings it back.
        assertEquals(listOf("b", "a", "d"), bg.atLaunch(last = "b", connected = listOf("a", "b"), saved = saved))
        // Disconnected (so not in connected), an always-connected host still connects.
        assertEquals(listOf("d"), bg.atLaunch(last = null, connected = emptyList(), saved = saved))
    }

    @Test
    fun onlyHostsNotKeptAreLetGoAndNeverTheOneOnScreen() {
        val bg = BackgroundHosts()
            .with("a", HostBackground(stay = false))
            .with("b", HostBackground(stay = false))
            .with("c", HostBackground(stay = false, always = true))
        assertEquals(listOf("b"), bg.toPark(listOf("a", "b", "c", "d"), onScreen = "a"))
    }

    @Test
    fun theThreeChoicesAreTheTwoSwitches() {
        for (keep in BackgroundKeep.entries) assertEquals(keep, HostBackground().withKeep(keep).keep)
        assertTrue(HostBackground().withKeep(BackgroundKeep.Always).stay)
        assertTrue(HostBackground().withKeep(BackgroundKeep.Off).kept.not())
    }

    @Test
    fun defaultsAreNotStored() {
        val bg = BackgroundHosts().with("a", HostBackground(stay = false)).with("a", HostBackground())
        assertTrue(bg.hosts.isEmpty())
    }

    @Test
    fun aMutedTabIsQuietAndOnlyThatTab() {
        val bg = HostBackground().withMuted("w1", true)
        assertTrue(bg.mutes("w1"))
        assertFalse(bg.mutes("w2"))
        // A pane Rex did not place in a tab is never muted.
        assertFalse(bg.mutes(null))
        assertFalse(bg.withMuted("w1", false).mutes("w1"))
    }

    @Test
    fun theOldestMutesGoPastTheLimitAndMutingAgainMakesATabTheNewest() {
        var bg = HostBackground()
        for (i in 1..HostBackground.MAX_MUTED) bg = bg.withMuted("w$i", true)
        assertEquals(HostBackground.MAX_MUTED, bg.muted.size)
        // w1 is the oldest, but muting it again makes it the newest: w2 goes first.
        bg = bg.withMuted("w1", true).withMuted("new", true)
        assertEquals(HostBackground.MAX_MUTED, bg.muted.size)
        assertTrue(bg.mutes("w1"))
        assertFalse(bg.mutes("w2"))
        assertTrue(bg.mutes("new"))
    }

    @Test
    fun aHostWithMutedTabsIsNotTheDefaultAndKeepsItsChoicesApartFromThem() {
        val muted = HostBackground().withMuted("w1", true)
        val bg = BackgroundHosts().with("a", muted)
        assertEquals(setOf("a"), bg.hosts.keys)
        // Changing the background choice leaves the mutes, and unmuting the last one is the default again.
        assertEquals(setOf("w1"), muted.withKeep(BackgroundKeep.Always).muted)
        assertTrue(muted.withMuted("w1", false).isDefault)
        assertTrue(bg.with("a", muted.withMuted("w1", false)).hosts.isEmpty())
        // A deleted host's mutes go with it.
        assertTrue(bg.keep(saved = listOf("b")).hosts.isEmpty())
        assertEquals(muted, bg.keep(saved = listOf("a")).of("a"))
    }
}
