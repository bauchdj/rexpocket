package me.leaver.rexpocket.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference

/**
 * Tracks the phone's terminal grid dimensions and pushes resize RPCs while this phone owns the pane.
 */
internal class PaneSizeSync(initial: TermSize = TermSize(80, 24, 8, 16)) {
    private val sizeRef = AtomicReference(initial)
    @Volatile private var lastResize: TermSize? = null

    /**
     * Bumped by what [run] waits on - a new size to send, or [wake] when whether the pane may be
     * sized changes - so it waits for that instead of polling every few hundred milliseconds.
     */
    private val news = MutableStateFlow(0L)

    /** Waits for news after [seen], at most [timeoutMs]. */
    private suspend fun awaitNews(seen: Long, timeoutMs: Long) {
        withTimeoutOrNull(timeoutMs) { news.first { it != seen } }
    }

    fun update(cols: Int, rows: Int, cellWidthPx: Int, cellHeightPx: Int) {
        val next = TermSize(
            cols.coerceIn(20, 400),
            rows.coerceAtLeast(1),
            cellWidthPx.coerceIn(1, 128),
            cellHeightPx.coerceIn(1, 128),
        )
        if (sizeRef.get() != next) {
            sizeRef.set(next)
            lastResize = null
            wake()
        }
    }

    /** Forces the next [run] iteration to re-send the current size. */
    fun invalidate() {
        lastResize = null
        wake()
    }

    /** Tells [run] that what decides whether the pane may be sized has changed. */
    fun wake() {
        news.update { it + 1 }
    }

    /** Applies the phone's size to the pane whenever it changes, while this phone owns it. */
    suspend fun run(
        attached: StateFlow<Boolean>,
        canResize: () -> Boolean,
        sendResize: suspend (TermSize) -> Unit,
    ) {
        while (true) {
            val seen = news.value
            val size = sizeRef.get()
            // A released pane is the desktop's, at the desktop's size. Sending ours would resize it
            // behind the user's back, which is the one thing release promises not to do.
            if (!canResize()) {
                awaitNews(seen, RELEASE_WAIT_MS)
                continue
            }
            if (lastResize != size) {
                try {
                    sendResize(size)
                    lastResize = size
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Nothing else starts this loop again, so it must not end here. A call cut short by
                    // a dropped connection waits for the next one, which forgets lastResize and so
                    // sends the size again; one Rex turned down is tried again in a moment.
                    if (attached.value) delay(RESIZE_RETRY_MS) else attached.first { it }
                    continue
                }
            }
            // update() and invalidate() forget lastResize and wake this; nothing else changes it,
            // so this is the wait for a new size. It is compared with the size now, not the one
            // sent: a size set while the call above was out is forgotten before its answer lands,
            // and the answer then records the older size as sent.
            while (true) {
                val now = news.value
                if (lastResize != sizeRef.get()) break
                awaitNews(now, SIZE_WAIT_MS)
            }
        }
    }

    private companion object {
        /** Wait before a resize Rex turned down is sent again. */
        const val RESIZE_RETRY_MS = 1_000L

        /** The longest a pane that may not be sized waits without news before it looks again. */
        const val RELEASE_WAIT_MS = 5_000L

        /** The longest the wait for a new size goes without news before it looks at the size again. */
        const val SIZE_WAIT_MS = 5_000L
    }
}
