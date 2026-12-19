package me.leaver.rexpocket.ui

import me.leaver.rexpocket.core.HostImportParse
import me.leaver.rexpocket.core.HostImportPlan
import me.leaver.rexpocket.core.HostListFormat
import me.leaver.rexpocket.core.ImportAddress
import me.leaver.rexpocket.core.ImportPlan
import me.leaver.rexpocket.core.RexHostList
import me.leaver.rexpocket.core.SshKeys
import me.leaver.rexpocket.data.SavedHost
import me.leaver.rexpocket.data.Sealed
import me.leaver.rexpocket.data.StoredSecrets
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a saved host becomes an import's host and back, without the keystore or Android. */
class HostImportMappingTest {
    private val fp = "SHA256:" + "A".repeat(42) + "A"

    private fun ssh(label: String = "agents", host: String = "agents.example.ts.net", key: String = "") = SavedHost(
        id = "1",
        label = label,
        host = host,
        port = 22,
        plaintext = true,
        viaTailscale = true,
        sshUser = "me",
        sshPrivateKey = key,
        sshHostKey = fp,
    )

    private fun planFor(text: String, known: List<SavedHost>) =
        ((ImportPlan.of(HostListFormat.parse(text) as HostImportParse.Parsed, known.map { it.known() })) as HostImportPlan.Planned).plan

    private fun file(name: String, dnsUri: String, fingerprint: String? = null): String =
        """{"format":"rexpocket-hosts/1","hosts":[{"name":"$name","dnsUri":"$dnsUri",""" +
            (fingerprint?.let { """"hostKeyFingerprint":"$it",""" } ?: "") + """"uri":null}]}"""

    @Test
    fun aSavedSshHostIsKnownByItsAddressAndHostKey() {
        val known = ssh().known()
        assertEquals(ImportAddress("me", "agents.example.ts.net", 22, true), known.address)
        assertEquals(fp, known.hostKey)
        assertEquals("agents", known.name)
    }

    @Test
    fun aHostOnARexPortKeepsItsPlaintextChoice() {
        val host = SavedHost(id = "2", label = "desk", host = "desk.example.com", port = 7297, plaintext = true)
        assertEquals(ImportAddress(null, "desk.example.com", 7297, true), host.importAddress())
        assertTrue(host.known().hasCredentials)
    }

    @Test
    fun aSealedSecretCountsAsCredentialsWithoutBeingOpened() {
        assertFalse(ssh().known().hasCredentials)
        val sealedKey = StoredSecrets(null, Sealed("sealed-text", null), null)
        assertTrue(ssh().copy(stored = sealedKey).known().hasCredentials)
        assertTrue(ssh().copy(stored = StoredSecrets(null, null, null, unreadable = true)).known().hasCredentials)
        assertTrue(ssh().copy(sshPassword = "pw").known().hasCredentials)
    }

    @Test
    fun anExportCarriesTheKeysCommentAndNeverTheKey() {
        val key = SshKeys.generate("rexpocket:agents")
        val exported = ssh(key = key.privateKey).exported()
        assertEquals("agents", exported.name)
        assertEquals(fp, exported.fingerprint)
        assertEquals("rexpocket:agents", exported.keyComment)
        val text = HostListFormat.write(listOf(exported)).text
        assertFalse(text.contains("PRIVATE"))
        assertFalse(text.contains(key.privateKey.lines()[1]))
    }

    @Test
    fun anImportRenamesAndMovesAHostAndKeepsItsSecrets() {
        val saved = ssh(key = "the-private-key").copy(sshPassphrase = "phrase")
        val plan = planFor(file("agents-2", "ssh://me@agents.example.com:2222"), listOf(saved.copy(label = "agents-2")))
        val changed = saved.copy(label = "agents-2").imported(plan.hosts.single(), key = null)
        assertEquals("agents.example.com", changed.host)
        assertEquals(2222, changed.port)
        assertFalse(changed.viaTailscale)
        assertEquals("me", changed.sshUser)
        assertEquals("the-private-key", changed.sshPrivateKey)
        assertEquals("phrase", changed.sshPassphrase)
        // No fingerprint in the file: what is pinned stays.
        assertEquals(fp, changed.sshHostKey)
    }

    @Test
    fun aFreshKeyReplacesThePasswordAndTheHostKeyIsPinned() {
        val saved = SavedHost(id = "3", label = "bare", host = "bare.example.com", port = 22, plaintext = true, sshUser = "me", sshPassword = "pw")
        val other = "SHA256:" + "B".repeat(42) + "A"
        val plan = planFor(file("bare", "ssh://me@bare.example.com:22", other), listOf(saved))
        val host = plan.hosts.single()
        // It signs in with a password already, so it gets no key of its own.
        assertFalse(host.needsKey)
        val kept = saved.imported(host, key = null)
        assertEquals("pw", kept.sshPassword)
        assertEquals(other, kept.sshHostKey)

        val key = SshKeys.generate("c")
        val keyed = saved.imported(host, key)
        assertEquals("", keyed.sshPassword)
        assertEquals(key.privateKey, keyed.sshPrivateKey)
    }

    @Test
    fun aHostRexNowListsOnAPortLosesItsSecretsAndItsHostKey() {
        val saved = ssh(key = "the-private-key").copy(sshPassword = "pw", sshPassphrase = "phrase")
        val parsed = RexHostList.read(JSONObject("""{"hosts":[{"label":"agents","endpoints":["agents.example.ts.net"]}]}"""))
        val plan = (ImportPlan.of(parsed as HostImportParse.Parsed, listOf(saved.known())) as HostImportPlan.Planned).plan
        val moved = saved.imported(plan.hosts.single(), key = null)
        assertFalse(moved.viaSsh)
        assertEquals("", moved.sshPrivateKey)
        assertEquals("", moved.sshPassword)
        assertEquals("", moved.sshPassphrase)
        assertEquals("", moved.sshHostKey)
        assertTrue(moved.viaTailscale)
    }
}
