package me.leaver.rexpocket.ui

import me.leaver.rexpocket.core.BlockInfo
import me.leaver.rexpocket.core.FileUpload
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.SessionView
import me.leaver.rexpocket.core.WindowInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a share may become: only other apps' content URIs are taken, so a crafted share cannot send
 * this app's own files (a `file:` path into its data, or its own provider) to a pane, and Send does
 * nothing until the pane is live, still there, and every file is one Rex takes.
 */
class ShareIntentTest {
    private val own = "me.leaver.rexpocket"

    @Test
    fun `another apps content uri is taken`() {
        assertTrue(takesSharedUri("content", "media.example", own))
        assertTrue(takesSharedUri("content", "com.android.providers.media.documents", own))
    }

    @Test
    fun `a file uri is never taken because it can name this apps private files`() {
        assertFalse(takesSharedUri("file", null, own))
        assertFalse(takesSharedUri("file", "", own))
    }

    @Test
    fun `this apps own provider is never taken`() {
        assertFalse(takesSharedUri("content", "$own.fileprovider", own))
        assertFalse(takesSharedUri("content", own, own))
    }

    @Test
    fun `a uri without a scheme or another scheme is not taken`() {
        assertFalse(takesSharedUri(null, "media.example", own))
        assertFalse(takesSharedUri("http", "media.example", own))
    }

    @Test
    fun `a file is too large only past what Rex takes`() {
        assertFalse(tooLargeForRex(null))
        assertFalse(tooLargeForRex(0))
        assertFalse(tooLargeForRex(FileUpload.MAX_BYTES))
        assertTrue(tooLargeForRex(FileUpload.MAX_BYTES + 1))
    }

    private val pane = ShareTarget("host", "s1", "b2")

    private fun block(id: String) = BlockInfo(id, "shell", null, null, null)

    private fun live(blocks: List<String>, phase: Phase = Phase.Live): PocketState {
        val tab = WindowInfo("w1", "Window", blocks.firstOrNull(), null, blocks.map { block(it) })
        return PocketState(phase = phase, views = mapOf("s1" to SessionView(1, "s1", "main", "w1", listOf(tab))))
    }

    private val paste = ShareOffer(ShareRequest("ls -la", emptyList()), pane, choosing = false)

    @Test
    fun `the pane is found in its tab`() {
        val state = live(listOf("b1", "b2"))
        assertEquals("w1", shareWindow(state, pane)?.id)
    }

    @Test
    fun `no pane is found for no target or no state or another session`() {
        val state = live(listOf("b1", "b2"))
        assertNull(shareWindow(state, null))
        assertNull(shareWindow(null, pane))
        assertNull(shareWindow(state, pane.copy(sessionId = "s2")))
    }

    @Test
    fun `send waits for a live host`() {
        assertTrue(paste.canSend(live(listOf("b2"))))
        assertFalse(paste.canSend(live(listOf("b2"), Phase.Connecting)))
        assertFalse(paste.canSend(live(listOf("b2"), Phase.Reconnecting)))
        assertFalse(paste.canSend(null))
    }

    @Test
    fun `send is off once the pane is gone`() {
        assertFalse(paste.canSend(live(listOf("b1"))))
    }

    @Test
    fun `send is off without a pane to go to`() {
        assertFalse(paste.copy(target = null, choosing = true).canSend(live(listOf("b2"))))
    }
}
