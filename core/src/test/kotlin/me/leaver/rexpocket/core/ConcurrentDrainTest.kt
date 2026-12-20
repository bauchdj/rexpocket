package me.leaver.rexpocket.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap

class ConcurrentDrainTest {
    @Test
    fun everyValueIsHandedOverOnceAndTheMapIsLeftEmpty() {
        val map = ConcurrentHashMap(mapOf("1" to "a", "2" to "b", "3" to "c"))
        val seen = ArrayList<String>()
        map.drain { seen += it }
        assertEquals(listOf("a", "b", "c"), seen.sorted())
        assertTrue(map.isEmpty())
    }

    @Test
    fun anEntryRemovedAsTheDrainStartsIsNotAnError() {
        // The only entry is answered (and so removed) after the drain has counted it and before
        // it reads it: the window `values.toList()` threw `NoSuchElementException` in, which ended
        // the connection's close handling before it could tell the session the connection was over.
        val map = RacingMap(ConcurrentHashMap(mapOf("1" to "a"))) { it.remove("1") }
        val seen = ArrayList<String>()
        map.drain { seen += it }
        assertTrue("answered by its own caller, so not handed over again: $seen", seen.isEmpty())
        assertTrue(map.isEmpty())
    }

    @Test
    fun anEntryRemovedAsTheDrainStartsLeavesTheOthersHandedOver() {
        val map = RacingMap(ConcurrentHashMap(mapOf("1" to "a", "2" to "b"))) { it.remove("1") }
        val seen = ArrayList<String>()
        map.drain { seen += it }
        assertEquals(listOf("b"), seen)
        assertTrue(map.isEmpty())
    }

    /**
     * A map whose views do what another thread can do to them: just before a view is read from the
     * start, [race] changes the map, once.
     */
    private class RacingMap<K : Any, V : Any>(
        private val inner: ConcurrentHashMap<K, V>,
        private val race: (ConcurrentHashMap<K, V>) -> Unit,
    ) : ConcurrentMap<K, V> by inner {
        private var raced = false

        private fun beforeRead() {
            if (raced) return
            raced = true
            race(inner)
        }

        override val keys: MutableSet<K>
            get() = object : MutableSet<K> by inner.keys {
                override fun iterator(): MutableIterator<K> {
                    beforeRead()
                    return inner.keys.iterator()
                }
            }

        override val values: MutableCollection<V>
            get() = object : MutableCollection<V> by inner.values {
                override fun iterator(): MutableIterator<V> {
                    beforeRead()
                    return inner.values.iterator()
                }
            }

        override val entries: MutableSet<MutableMap.MutableEntry<K, V>>
            get() = object : MutableSet<MutableMap.MutableEntry<K, V>> by inner.entries {
                override fun iterator(): MutableIterator<MutableMap.MutableEntry<K, V>> {
                    beforeRead()
                    return inner.entries.iterator()
                }
            }
    }
}
