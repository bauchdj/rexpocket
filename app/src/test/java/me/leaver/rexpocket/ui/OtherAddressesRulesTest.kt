package me.leaver.rexpocket.ui

import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.data.SavedHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the host dialog and the home list make of a host's other addresses, with no screen. */
class OtherAddressesRulesTest {
    private val plain = SavedHost(id = "p", label = "p", host = "mac.local", port = 7297, plaintext = true)
    private val ssh = SavedHost(id = "s", label = "s", host = "mac.local", port = 22, plaintext = true, sshUser = "me")

    @Test
    fun nothingTypedIsNothingToAdd() {
        assertEquals(PendingAddress.None, pendingAddress("  ", emptyList(), plain.mainRoute(), ""))
    }

    @Test
    fun anAddressTypedAndNotAddedIsAddedAsThePhoneWritesIt() {
        assertEquals(
            PendingAddress.Ready("ws://192.168.1.20:7297"),
            pendingAddress(" 192.168.1.20 ", emptyList(), plain.mainRoute(), ""),
        )
        // An SSH address without an account takes the host's own.
        assertEquals(
            PendingAddress.Ready("ssh://me@192.168.1.20:22"),
            pendingAddress("ssh://192.168.1.20", emptyList(), ssh.mainRoute(), "me"),
        )
    }

    @Test
    fun anAddressTheListHasIsNotAddedAgain() {
        val have = listOf("ws://192.168.1.20:7297")
        assertEquals(PendingAddress.None, pendingAddress("192.168.1.20", have, plain.mainRoute(), ""))
        assertEquals(PendingAddress.None, pendingAddress("WS://192.168.1.20:7297", have, plain.mainRoute(), ""))
    }

    @Test
    fun textThatIsNotAnAddressStopsSaving() {
        assertEquals(PendingAddress.Unreadable, pendingAddress("mac:notaport", emptyList(), plain.mainRoute(), ""))
    }

    @Test
    fun anAddressOfAnotherKindIsKeptForTheListToSayItIsNeverTried() {
        // Readable, so Save is not stopped, and kept as typed; the list shows why it is not dialed.
        assertEquals(
            PendingAddress.Ready("ssh://me@192.168.1.20"),
            pendingAddress("ssh://me@192.168.1.20", emptyList(), plain.mainRoute(), ""),
        )
    }

    @Test
    fun theAddressInUseIsSaidOnlyWhenItIsNotTheHostsOwn() {
        val host = plain.copy(fallbacks = listOf("ws://192.168.1.20:7297"))
        assertNull(otherAddressInUse(host, PocketState(endpointLabel = "mac.local:7297")))
        assertNull(otherAddressInUse(host, PocketState()))
        assertEquals("192.168.1.20:7297", otherAddressInUse(host, PocketState(endpointLabel = "192.168.1.20:7297")))
        // A host with one address has no other to say.
        assertNull(otherAddressInUse(plain, PocketState(endpointLabel = "192.168.1.20:7297")))
    }

    @Test
    fun theChecksAreTheOtherAddressesAHostWouldTry() {
        val host = ssh.copy(sshPassword = "pw", sshHostKey = "SHA256:x", fallbacks = listOf("ssh://192.168.1.20", "ws://10.0.0.2:7297"))
        val checks = host.otherCheckTargets { false }

        // The address of another kind is never dialed, so it is not checked.
        assertEquals(listOf("ssh://me@192.168.1.20:22"), checks.map { it.first })
        val target = checks.single().second
        assertEquals("192.168.1.20", target.host)
        assertEquals("me", target.sshUser)
        assertEquals("SHA256:x", target.hostKey)
        assertEquals("pw", target.credentials.password)
    }

    @Test
    fun theChecksIncludeOtherAddressesWhileTheSwitchIsOff() {
        val host = plain.copy(fallbacks = listOf("ws://192.168.1.20:7297"), tryOthers = false)
        assertEquals(listOf("ws://192.168.1.20:7297"), host.otherCheckTargets { false }.map { it.first })
    }
}
