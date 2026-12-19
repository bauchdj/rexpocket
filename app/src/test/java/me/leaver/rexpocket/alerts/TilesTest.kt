package me.leaver.rexpocket.alerts

import me.leaver.rexpocket.core.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The Quick Settings tiles' model: what a tile keeps in the preferences, which tile a host is on, and
 * what a host's connection makes a tile say and do. The tile services themselves need Android.
 */
class TilesTest {
    @Test
    fun aHostIsKeptAsHostColonItsId() {
        assertEquals("host:h1", tileValue("h1"))
        assertEquals("h1", tileHost("host:h1"))
        assertEquals("a:b", tileHost(tileValue("a:b")))
    }

    @Test
    fun anythingButAHostReadsAsAFreeTile() {
        assertNull(tileHost(null))
        assertNull(tileHost(""))
        assertNull(tileHost("host:"))
        // A binding another build kept, such as a tailnet's, is not a host's.
        assertNull(tileHost("tailnet:default"))
        assertNull(tileHost("h1"))
    }

    @Test
    fun aHostIsOnTheSlotItIsBoundTo() {
        val slots = TileSlots(listOf("a", null, "c"))
        assertEquals(1, slots.slotOf("a"))
        assertEquals(3, slots.slotOf("c"))
        assertNull(slots.slotOf("b"))
    }

    @Test
    fun aHostGetsItsOwnSlotThenTheFirstFreeOne() {
        val slots = TileSlots(listOf("a", null, "c"))
        assertEquals(3, slots.slotFor("c"))
        assertEquals(2, slots.slotFor("b"))
        assertNull(TileSlots(listOf("a", "b", "c")).slotFor("d"))
    }

    @Test
    fun bindingAHostMovesItOffTheTileItWasOn() {
        val moved = TileSlots(listOf("a", null, "c")).with(2, "a")
        assertEquals(listOf(null, "a", "c"), moved.hosts)
    }

    @Test
    fun bindingReplacesWhatWasOnTheSlot() {
        assertEquals(listOf("d", "b", null), TileSlots(listOf("a", "b", null)).with(1, "d").hosts)
        assertEquals(listOf("a", "b", null), TileSlots(listOf("a", "b", null)).with(1, "a").hosts)
    }

    @Test
    fun clearingFreesOnlyThatSlot() {
        assertEquals(listOf("a", null, "c"), TileSlots(listOf("a", "b", "c")).with(2, null).hosts)
    }

    @Test
    fun aConnectionsPhaseIsWhatItsTileSays() {
        assertEquals(TileLink.Off, tileLink(null))
        assertEquals(TileLink.Off, tileLink(Phase.Idle))
        assertEquals(TileLink.Connecting, tileLink(Phase.Connecting))
        assertEquals(TileLink.Connecting, tileLink(Phase.Reconnecting))
        assertEquals(TileLink.Connected, tileLink(Phase.Live))
        assertEquals(TileLink.Failed, tileLink(Phase.Failed))
    }

    @Test
    fun aTapConnectsWhatIsOffRetriesWhatFailedAndDisconnectsTheRest() {
        assertEquals(TileTap.Connect, tapOf(TileLink.Off))
        assertEquals(TileTap.Retry, tapOf(TileLink.Failed))
        assertEquals(TileTap.Disconnect, tapOf(TileLink.Connecting))
        assertEquals(TileTap.Disconnect, tapOf(TileLink.Connected))
    }

    @Test
    fun theBackgroundTileSaysAllowNotificationsBeforeAnythingElse() {
        assertEquals(BackgroundWord.AllowNotifications, backgroundWord(allowed = false, on = true, hosts = 2))
        assertEquals(BackgroundWord.AllowNotifications, backgroundWord(allowed = false, on = false, hosts = 0))
    }

    @Test
    fun theBackgroundTileSaysOffOrOnWithItsHosts() {
        assertEquals(BackgroundWord.Off, backgroundWord(allowed = true, on = false, hosts = 3))
        assertEquals(BackgroundWord.On, backgroundWord(allowed = true, on = true, hosts = 0))
        assertEquals(BackgroundWord.OnWithHosts, backgroundWord(allowed = true, on = true, hosts = 1))
    }
}
