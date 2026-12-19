package me.leaver.rexpocket.alerts

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The background tile's subtitle: what it says in each state. The tile services themselves need
 * Android; what the three bound tiles keep and do is in TileStoreTest and core's ConnectableTest.
 */
class TilesTest {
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
