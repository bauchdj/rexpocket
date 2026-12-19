package me.leaver.rexpocket.net

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A network that comes is a reason to dial at once. Only the network the phone already had when
 * the watch started is not: its callback is the system telling the watch what is there.
 */
class NetworkMovesTest {
    private var now = 0L
    private val scheduled = mutableListOf<Pair<Long, Runnable>>()
    private var changes = 0

    private val moves = NetworkMoves<String>(
        postDelayed = { run, delayMs -> scheduled += (now + delayMs) to run },
        removeCallbacks = { run -> scheduled.removeAll { it.second === run } },
        onChange = { changes++ },
    )

    private fun pass(ms: Long) {
        val until = now + ms
        while (true) {
            val next = scheduled.filter { it.first <= until }.minByOrNull { it.first } ?: break
            scheduled.remove(next)
            now = next.first
            next.second.run()
        }
        now = until
    }

    /**
     * The app opened in a tunnel, on a plane, from a notification with no signal: every host fails
     * and backs off. When the network comes the hosts dial at once, instead of waiting out a backoff
     * of up to a minute while the person looks at "Can't reach".
     */
    @Test
    fun aNetworkThatComesAfterAStartWithNoneIsAChange() {
        moves.start(null)
        moves.available("wifi")
        assertEquals("a network came after none", 1, changes)
    }

    @Test
    fun theNetworkThereAtTheStartIsNoChange() {
        moves.start("wifi")
        moves.available("wifi")
        pass(NetworkMoves.DEBOUNCE_MS * 2)
        assertEquals("the network that was there", 0, changes)
        // Mobile data after Wi-Fi is a change, once it held, and Wi-Fi again after a gap with none.
        moves.available("mobile")
        assertEquals("not before the move held", 0, changes)
        pass(NetworkMoves.DEBOUNCE_MS + 100)
        assertEquals(1, changes)
        assertEquals(true, moves.lost("mobile"))
        moves.available("wifi")
        assertEquals(2, changes)
    }

    /**
     * Wi-Fi handing over to mobile data and back a moment later, as at the edge of a Wi-Fi: the
     * hosts' sockets are still on the network they started on, so nobody redials.
     */
    @Test
    fun aFlapToAnotherNetworkAndBackIsNoChange() {
        moves.start("wifi")
        moves.available("mobile")
        pass(500)
        moves.available("wifi")
        pass(NetworkMoves.DEBOUNCE_MS * 2)
        assertEquals("a flap and back", 0, changes)
        // A burst that ends on another network is one change.
        moves.available("mobile")
        pass(500)
        moves.available("other")
        pass(NetworkMoves.DEBOUNCE_MS * 2)
        assertEquals("one change for the burst", 1, changes)
    }

    @Test
    fun aNetworkThatWentIsNotTheCurrentOne() {
        moves.start("wifi")
        assertEquals(false, moves.lost("mobile"))
        assertEquals("wifi", moves.current)
        assertEquals(true, moves.lost("wifi"))
        assertEquals(null, moves.current)
    }

    @Test
    fun stoppingDropsAMoveStillWaiting() {
        moves.start("wifi")
        moves.available("mobile")
        moves.stop()
        pass(NetworkMoves.DEBOUNCE_MS * 2)
        assertEquals(0, changes)
    }
}
