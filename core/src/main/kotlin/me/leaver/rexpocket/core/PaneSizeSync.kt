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

    /**
     * Applies the phone's size to the pane whenever it changes, while this phone owns it. A size Rex
     * refused for good ([refusedForGood]) is told to [refused] once and not sent again until the size
     * changes or [invalidate] says the pane's holder did.
     */
    suspend fun run(
        attached: StateFlow<Boolean>,
        canResize: () -> Boolean,
        refused: (TermSize, RexCallException) -> Unit = { _, _ -> },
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
                } catch (e: Exception) {
                    if (e is RexCallException && e.refusedForGood) {
                        // The same size sent again gets the same answer, once a second for as long as
                        // the pane is shown (Rex 1.1.0's 409 for a Viewer sized as a terminal). It
                        // counts as answered, so the wait below is for a new size.
                        lastResize = size
                        refused(size, e)
                    } else {
                        // Nothing else starts this loop again, so it must not end here. A call cut
                        // short by a dropped connection waits for the next one, which forgets
                        // lastResize and so sends the size again; one Rex could not answer now (a
                        // timeout, a 5xx) is tried again in a moment.
                        if (attached.value) delay(RESIZE_RETRY_MS) else attached.first { it }
                        continue
                    }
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
        /** Wait before a resize Rex could not answer (not one it refused for good) is sent again. */
        const val RESIZE_RETRY_MS = 1_000L

        /** The longest a pane that may not be sized waits without news before it looks again. */
        const val RELEASE_WAIT_MS = 5_000L

        /** The longest the wait for a new size goes without news before it looks at the size again. */
        const val SIZE_WAIT_MS = 5_000L
    }
}

/**
 * Rex turned the call down for good: a client error other than a timeout (408) or a rate limit
 * (429), which the same call sent again gets again. A 5xx, or no answer, may pass.
 */
internal val RexCallException.refusedForGood: Boolean get() = status in 400..499 && status != 408 && status != 429

internal const val TERMINAL_RESIZE = "com.superlogical.terminal.resize"

/**
 * The newest Rex whose panes are all terminals: 1.0.1, the stable release. Up to it the phone sizes
 * every pane with [TERMINAL_RESIZE], as it always has.
 */
internal const val TERMINAL_PANES_API_REVISION = 31

/**
 * The method that sizes a pane: the `resize` of the program that made its block. Rex 1.1.0 (API
 * revision 64) takes a block's methods only under its creator's name (`creator_name` in the view)
 * and refuses [TERMINAL_RESIZE] for a Viewer (`com.superlogical.viewer`) or a File browser
 * (`com.superlogical.fs`) with 409 `conflict`; `com.superlogical.viewer.resize` and
 * `com.superlogical.fs.resize` take the terminal's arguments. A Rex up to
 * [TERMINAL_PANES_API_REVISION] ([serverRevision] is its welcome's `api_server_revision`), and a
 * block that names no creator, keep [TERMINAL_RESIZE].
 */
internal fun resizeMethod(serverRevision: Int, creator: String?): String =
    if (serverRevision <= TERMINAL_PANES_API_REVISION || creator.isNullOrBlank()) TERMINAL_RESIZE else "$creator.resize"
