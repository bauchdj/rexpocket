package me.leaver.rexpocket.core

import java.util.concurrent.ConcurrentMap

/**
 * Takes every entry out of the map and hands each value to [each], once, while other threads add
 * and remove entries.
 *
 * `values.toList()` then `clear()` is not that. A collection's `toList` reads its size and then its
 * first element, so an entry removed between the two (a call answered as its connection closes)
 * throws `NoSuchElementException`, and one added between the two is cleared without being handed
 * over. A value is handed over by whoever removes it, so no value is handed over twice.
 */
internal fun <K : Any, V : Any> ConcurrentMap<K, V>.drain(each: (V) -> Unit) {
    for (key in keys) remove(key)?.let(each)
}
