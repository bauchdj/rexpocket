package me.leaver.rexpocket.alerts

import android.app.Application
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.core.Connectable
import me.leaver.rexpocket.ui.freshApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the pool of three tiles keeps: a host or the tailnet per slot, in the preferences as
 * `tile.<slot>` = `host:<id>` or `tailnet:<id>`, so the tiles an earlier build bound keep their binding.
 */
@RunWith(AndroidJUnit4::class)
class TileStoreTest {
    private lateinit var app: Application

    private val mac = Connectable.host("mac")
    private val pi = Connectable.host("pi")
    private val tailnet = Connectable.tailnet("tailscale")

    @Before
    fun clean() {
        app = freshApp()
    }

    private fun prefs() = app.getSharedPreferences("rexpocket", Context.MODE_PRIVATE)

    @Test
    fun aBindingIsKeptAsItsKeyUnderTheSlot() {
        val store = TileStore(app)
        store.bind(1, mac)
        store.bind(3, tailnet)
        assertEquals("host:mac", prefs().getString("tile.1", null))
        assertEquals("tailnet:tailscale", prefs().getString("tile.3", null))
        assertEquals(listOf(mac, null, tailnet), store.all())
    }

    @Test
    fun aBindingAnEarlierBuildKeptIsRead() {
        prefs().edit().putString("tile.2", "host:h1").putString("tile.1", "").putString("tile.3", "pane:x").commit()
        val store = TileStore(app)
        assertEquals(Connectable.host("h1"), store.of(2))
        assertNull(store.of(1))
        assertNull(store.of(3))
    }

    @Test
    fun anItemGetsItsOwnSlotThenTheFirstFreeOne() {
        val store = TileStore(app)
        store.bind(1, mac)
        store.bind(3, tailnet)
        assertEquals(3, store.slotFor(tailnet))
        assertEquals(2, store.slotFor(pi))
        store.bind(2, Connectable.host("other"))
        assertNull(store.slotFor(pi))
        assertEquals(1, store.slotOf(mac))
        assertNull(store.slotOf(pi))
    }

    @Test
    fun assigningMovesAnItemOffTheTileItWasOn() {
        TileStore.assign(app, 1, mac)
        TileStore.assign(app, 2, tailnet)
        TileStore.assign(app, 2, mac)
        assertEquals(listOf<Connectable?>(null, mac, null), TileStore(app).all())
        assertNull(prefs().getString("tile.1", null))
    }

    @Test
    fun assigningReplacesWhatWasOnTheSlotAndNullFreesIt() {
        TileStore.assign(app, 1, mac)
        TileStore.assign(app, 1, tailnet)
        assertEquals(tailnet, TileStore(app).of(1))
        TileStore.assign(app, 1, null)
        assertNull(TileStore(app).of(1))
    }

    @Test
    fun removingFreesOnlyTheTileThatShowsTheItem() {
        TileStore.assign(app, 1, mac)
        TileStore.assign(app, 2, pi)
        TileStore.remove(app, mac)
        assertEquals(listOf<Connectable?>(null, pi, null), TileStore(app).all())
    }

    @Test
    fun whetherATileIsInQuickSettingsIsKeptApartFromItsBinding() {
        val store = TileStore(app)
        assertNull(store.added(1))
        store.setAdded(1, true)
        assertEquals(true, prefs().getBoolean("tile.1.added", false))
        assertEquals(true, store.added(1))
        store.setAdded(1, false)
        assertEquals(false, store.added(1))
        assertNull(store.of(1))
    }
}
