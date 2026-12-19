package me.leaver.rexpocket.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AlertSignerTest {
    private val signer = AlertSigner(ByteArray(32) { it.toByte() })

    @Test
    fun aSignatureOpensWhatItWasMadeFor() {
        val sig = signer.sign("open", "host", "s1", "b1")
        assertTrue(signer.verify(sig, "open", "host", "s1", "b1"))
    }

    @Test
    fun anyChangedFieldIsRefused() {
        val sig = signer.sign("open", "host", "s1", "b1")
        assertFalse(signer.verify(sig, "open", "host", "s1", "b2"))
        assertFalse(signer.verify(sig, "open", "other", "s1", "b1"))
        assertFalse(signer.verify(sig, "open", "host", "s1"))
    }

    @Test
    fun oneKindOfLinkIsNotAnother() {
        val host = signer.sign("host", "h1")
        assertFalse(signer.verify(host, "open", "h1"))
    }

    @Test
    fun whereOneFieldEndsAndTheNextBeginsIsPartOfTheSignature() {
        assertNotEquals(signer.sign("open", "ab", "c"), signer.sign("open", "a", "bc"))
    }

    @Test
    fun anotherInstallsKeyIsRefused() {
        val other = AlertSigner(ByteArray(32) { (it + 1).toByte() })
        assertFalse(other.verify(signer.sign("open", "h", "s", "b"), "open", "h", "s", "b"))
    }

    @Test
    fun noSignatureOrJunkIsRefused() {
        assertFalse(signer.verify(null, "open", "h"))
        assertFalse(signer.verify("", "open", "h"))
        assertFalse(signer.verify("not base64 !!", "open", "h"))
    }

    @Test
    fun aSignatureReadsBackAfterTheSignerIsMadeAgainFromTheSameKey() {
        val key = AlertSigner.newKey()
        val sig = AlertSigner(key).sign("open", "h", "s", "b")
        assertTrue(AlertSigner(key).verify(sig, "open", "h", "s", "b"))
        assertEquals(AlertSigner.MIN_KEY_BYTES, key.size)
    }

    @Test
    fun aShortKeyIsRefused() {
        try {
            AlertSigner(ByteArray(8))
            fail("a short key made a signer")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun theSignerNamesNoKey() {
        assertEquals("AlertSigner", signer.toString())
    }
}
