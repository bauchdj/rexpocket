package me.leaver.rexpocket.ui

import android.hardware.biometrics.BiometricPrompt
import org.junit.Assert.assertEquals
import org.junit.Test

class AppLockGateTest {
    @Test
    fun `the person putting the prompt away is a no`() {
        assertEquals(AuthResult.Cancelled, AppLockGate.resultOf(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "Cancelled"))
        assertEquals(AuthResult.Cancelled, AppLockGate.resultOf(BiometricPrompt.BIOMETRIC_ERROR_CANCELED, null))
        assertEquals(AuthResult.Cancelled, AppLockGate.resultOf(13, "Use another way"))
    }

    @Test
    fun `any other error is the phone failing to ask, in its own words`() {
        assertEquals(AuthResult.Failed("No PIN, pattern or password set"), AppLockGate.resultOf(14, "No PIN, pattern or password set"))
        assertEquals(AuthResult.Failed("error 1"), AppLockGate.resultOf(1, ""))
        assertEquals(AuthResult.Failed("error 1"), AppLockGate.resultOf(1, null))
    }
}
