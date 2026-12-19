package me.leaver.rexpocket.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Which hosts are connected is read by an app Android starts without a screen, and by the next
 * version of the app: the key and the shape of what is kept under it do not change.
 */
class ConnectedHostsTest {
    @Test
    fun theKeyIsTheOneAnInstalledAppWroteIt() {
        assertEquals("connected_hosts", HostStore.KEY_CONNECTED_HOSTS)
    }

    @Test
    fun aStoredListKeepsItsOrderAndSaysWhichAreDisconnected() {
        val raw = encodeConnectedHosts(listOf("b", "a", "b"))
        assertEquals("""["b","a"]""", raw)
        // The list is the whole truth once it is written: "c" was disconnected.
        assertEquals(listOf("b", "a"), connectedHostsFrom(raw, emptySet(), listOf("a", "b", "c")))
        assertEquals(emptyList<String>(), connectedHostsFrom("[]", emptySet(), listOf("a")))
    }

    @Test
    fun withNoListEveryHostConnectsButThoseADisconnectOptedOut() {
        assertEquals(listOf("a", "c"), connectedHostsFrom(null, setOf("b"), listOf("a", "b", "c")))
        // A list that cannot be read is no list.
        assertNull(decodeConnectedHosts("not json"))
        assertEquals(listOf("a"), connectedHostsFrom("not json", emptySet(), listOf("a")))
    }
}
