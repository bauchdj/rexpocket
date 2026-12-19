package me.leaver.rexpocket.net

import android.content.ContextWrapper
import me.leaver.rexpocket.core.IdentitySupport
import me.leaver.rexpocket.core.TailnetBackend
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * A box hands its node's identity file over and takes it back for the settings backup: the file of
 * the account's directory, whole or not at all, never over a login the account holds.
 */
class TailnetIdentityFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val identity = """{"_machinekey":"cHJpdmF0ZQ=="}""".toByteArray()

    private class Box(private val files: File?, private val file: String?) : TailnetBox(ContextWrapper(null), TailnetBackend.Tailscale) {
        override val identityFile: String? get() = file
        override fun open(config: TailnetConfig, hostname: String, events: NodeEvents): RunningNode = error("not started here")
        override fun failureMessage(e: Exception): String = "$name: ${e.message}"
        override fun profileDirectory(profile: String): File? = files?.let { tailnetProfileDirectory(it, profile) }
    }

    private fun box(file: String? = "tailscaled.state") = Box(tmp.root, file)

    @Test
    fun anAccountsFileIsReadAndPutBackAsTheSameBytes() {
        val box = box()
        assertEquals(IdentitySupport.Yes, box.identitySupport())
        assertNull(box.readIdentity("work"))
        assertEquals(false, box.hasIdentity("work"))
        box.restoreIdentity("work", identity)
        assertEquals(true, box.hasIdentity("work"))
        assertArrayEquals(identity, box.readIdentity("work"))
        assertTrue(File(tmp.root, "tailscale-profiles/work/tailscaled.state").isFile)
        assertFalse("no half-written file is left", File(tmp.root, "tailscale-profiles/work/tailscaled.state.restore").exists())
        // The first account keeps the backend's own directory.
        box.restoreIdentity("", identity)
        assertTrue(File(tmp.root, "tailscale/tailscaled.state").isFile)
    }

    @Test
    fun aLoginTheAccountHoldsIsNeverOverwritten() {
        val box = box()
        box.restoreIdentity("work", identity)
        try {
            box.restoreIdentity("work", """{"_machinekey":"other"}""".toByteArray())
            fail("overwrote a login")
        } catch (e: TailnetException) {
            assertTrue(e.message!!.contains("already holds"))
        }
        assertArrayEquals(identity, box.readIdentity("work"))
    }

    @Test
    fun aBackendThatKeepsNoFileHereSaysSo() {
        val box = box(file = null)
        assertTrue(box.identitySupport() is IdentitySupport.No)
        assertNull(box.hasIdentity("work"))
        assertNull(box.readIdentity("work"))
        try {
            box.restoreIdentity("work", identity)
            fail("restored where no file is kept")
        } catch (e: TailnetException) {
            assertTrue(e.message!!.contains("cannot restore"))
        }
    }

    @Test
    fun aBoxWithNoFilesDirectoryCannotRestoreEither() {
        val box = Box(files = null, file = "tailscaled.state")
        assertTrue(box.identitySupport() is IdentitySupport.No)
        assertNull(box.readIdentity(""))
    }

    @Test
    fun anOversizedOrEmptyFileIsNotAnIdentity() {
        val box = box()
        val dir = File(tmp.root, "tailscale").also { it.mkdirs() }
        File(dir, "tailscaled.state").writeBytes(ByteArray(0))
        assertEquals(false, box.hasIdentity(""))
        assertNull(box.readIdentity(""))
        File(dir, "tailscaled.state").writeBytes(ByteArray(64 * 1024) { 'a'.code.toByte() })
        assertNull(box.readIdentity(""))
    }
}
