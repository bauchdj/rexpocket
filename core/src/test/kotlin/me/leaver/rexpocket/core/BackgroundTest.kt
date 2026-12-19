package me.leaver.rexpocket.core

import org.junit.Assert.assertEquals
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
}
