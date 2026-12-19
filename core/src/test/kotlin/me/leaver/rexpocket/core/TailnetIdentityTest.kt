package me.leaver.rexpocket.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

/**
 * The settings backup's opt-in node identity, sealed with the SSH credentials' passphrase scheme:
 * it round-trips, a wrong passphrase opens nothing, an identity whose account is in use is refused,
 * an older file still imports, and no secret is in the JSON unless it was asked for.
 */
class TailnetIdentityTest {
    private val fast = BackupCrypto.MIN_ITERATIONS
    private val pass = "correct horse battery"

    private val agents = ExportedHost("agents", ImportAddress("me", "agents.example.com", 22, true), null, null)

    // Markers a secret would show up as in the file's text.
    private val netbirdKey = "NETBIRD-WG-PRIVATE-MARKER-0123456789abcdef="
    private val tailscaleKey = "TAILSCALE-NODE-KEY-MARKER-9876543210"
    private val netbirdConfig = """{"PrivateKey":"$netbirdKey","ManagementURL":{"Scheme":"https","Host":"nb.example.com:443"},"WgPort":51820}"""
    private val tailscaleState = """{"_machinekey":"$tailscaleKey","_current-profile":"cHJvZmlsZQ=="}"""

    private val tsIdentity = TailnetIdentity("tailscale", "Tailscale", first = true, tailscaleState.toByteArray())
    private val nbIdentity = TailnetIdentity("netbird-addon", "Netbird (add-on)", first = true, netbirdConfig.toByteArray())

    private fun snapshot(vararg identities: TailnetIdentity) = SettingsSnapshot(hosts = listOf(agents), identities = identities.toList())

    private fun parsed(text: String): SettingsBackup = when (val p = SettingsFormat.parse(text)) {
        is SettingsParse.Parsed -> p.backup
        is SettingsParse.Failed -> throw AssertionError("refused: ${p.problem}")
    }

    @Test
    fun identitiesRoundTripThroughTheSealedBox() {
        val export = SettingsFormat.write(snapshot(tsIdentity, nbIdentity), passphrase = pass, iterations = fast)
        assertEquals(2, export.sealedTailnets)
        val b = parsed(export.text)
        assertEquals(2, b.secrets!!.tailnets)
        assertEquals(0, b.secrets!!.hosts)
        val opened = SettingsFormat.open(b, b.secrets!!, pass) as OpenedSecrets.Opened
        assertEquals(listOf(tsIdentity, nbIdentity), opened.tailnets)
        assertArrayEquals(nbIdentity.data, opened.tailnets[1].data)
        assertTrue(opened.hosts.isEmpty())
        // The file names none of what is in the box as left behind.
        assertTrue(NotRestored.entries.none { it.name.contains("Identit") })
    }

    @Test
    fun theSshCredentialsAndTheIdentitiesShareOneBoxAndOnePassphrase() {
        val agentsKey = SshKeys.generate("rexpocket:agents")
        val snapshot = SettingsSnapshot(
            hosts = listOf(agents),
            secrets = listOf(HostSecret("agents", null, agentsKey.privateKey, null)), identities = listOf(tsIdentity),
        )
        val b = parsed(SettingsFormat.write(snapshot, passphrase = pass, iterations = fast).text)
        assertEquals(1, b.secrets!!.hosts)
        assertEquals(1, b.secrets!!.tailnets)
        val opened = SettingsFormat.open(b, b.secrets!!, pass) as OpenedSecrets.Opened
        assertEquals(setOf("agents"), opened.hosts.keys)
        assertEquals(listOf(tsIdentity), opened.tailnets)
    }

    @Test
    fun aWrongPassphraseOpensNoIdentity() {
        val b = parsed(SettingsFormat.write(snapshot(tsIdentity), passphrase = pass, iterations = fast).text)
        for (wrong in listOf("Correct horse battery", "correct horse batter", "")) {
            try {
                SettingsFormat.open(b, b.secrets!!, wrong)
                fail("opened with \"$wrong\"")
            } catch (e: WrongPassphraseException) {
                // The identity stays sealed.
            }
        }
    }

    @Test
    fun noSecretIsInTheJsonUnlessItWasAskedFor() {
        fun leaks(text: String): List<String> {
            val b64 = Base64.getEncoder()
            val secrets = listOf(
                netbirdKey, tailscaleKey, "PrivateKey", "_machinekey",
                b64.encodeToString(tsIdentity.data), b64.encodeToString(nbIdentity.data),
                b64.encodeToString(netbirdKey.toByteArray()), b64.encodeToString(tailscaleKey.toByteArray()),
            )
            // Every string of the document, wherever it sits, not just the text.
            val strings = ArrayList<String>()
            fun walk(v: Any?) {
                when (v) {
                    is JSONObject -> v.keys().forEach { k -> strings += k; walk(v.opt(k)) }
                    is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i))
                    is String -> strings += v
                }
            }
            walk(JSONObject(text))
            return secrets.filter { s -> text.contains(s) || strings.any { it.contains(s) } }
        }

        // No passphrase: identities handed in are not written, and nothing is sealed.
        val bare = SettingsFormat.write(snapshot(tsIdentity, nbIdentity))
        assertEquals(0, bare.sealedTailnets)
        assertTrue(leaks(bare.text).isEmpty())
        assertFalse(JSONObject(bare.text).has("secrets"))
        // A passphrase for the SSH keys alone, with no identity asked for: none is in the box.
        val keysOnly = SettingsFormat.write(snapshot(), passphrase = pass, iterations = fast)
        assertEquals(0, keysOnly.sealedTailnets)
        assertEquals(0, JSONObject(keysOnly.text).getJSONObject("secrets").getInt("tailnets"))
        assertTrue(leaks(keysOnly.text).isEmpty())
        // Asked for: sealed, so still not a word of it in the file, and nothing opens without the passphrase.
        val sealed = SettingsFormat.write(snapshot(tsIdentity, nbIdentity), passphrase = pass, iterations = fast)
        assertEquals(2, JSONObject(sealed.text).getJSONObject("secrets").getInt("tailnets"))
        assertTrue(leaks(sealed.text).isEmpty())
    }

    @Test
    fun anIdentityThatIsNotAFileOfItsBackendIsNeverExported() {
        val notJson = TailnetIdentity("tailscale", "Tailscale", true, "not json".toByteArray())
        val empty = TailnetIdentity("tailscale", "Work", false, "{}".toByteArray())
        val noKey = TailnetIdentity("netbird", "Netbird", true, """{"WgPort":1}""".toByteArray())
        val huge = TailnetIdentity("tailscale", "Big", false, ("""{"k":"""" + "a".repeat(TailnetIdentityRules.MAX_BYTES) + """"}""").toByteArray())
        val export = SettingsFormat.write(snapshot(notJson, empty, noKey, huge, nbIdentity), passphrase = pass, iterations = fast)
        assertEquals(1, export.sealedTailnets)
        val b = parsed(export.text)
        assertEquals(listOf(nbIdentity), (SettingsFormat.open(b, b.secrets!!, pass) as OpenedSecrets.Opened).tailnets)
    }

    /** A box as a build without identities sealed it: only `hosts`, no `tailnets` in it or its header. */
    private fun oldBox(): String {
        val root = JSONObject(SettingsFormat.write(snapshot(), passphrase = pass, iterations = fast).text)
        val box = BackupCrypto.seal("""{"hosts":[]}""".toByteArray(), pass, SettingsFormat.SECRETS_AAD, fast)
        root.put(
            "secrets",
            JSONObject().put("kdf", BackupCrypto.KDF).put("iterations", box.iterations).put("salt", Base64.getEncoder().encodeToString(box.salt))
                .put("cipher", BackupCrypto.CIPHER).put("nonce", Base64.getEncoder().encodeToString(box.nonce))
                .put("hosts", 0).put("data", Base64.getEncoder().encodeToString(box.data)),
        )
        return root.toString()
    }

    @Test
    fun anOlderFileWithItsSealedBoxStillImportsWithNoIdentity() {
        val b = parsed(oldBox())
        assertEquals(0, b.secrets!!.tailnets)
        val opened = SettingsFormat.open(b, b.secrets!!, pass) as OpenedSecrets.Opened
        assertTrue(opened.tailnets.isEmpty())
        assertTrue(opened.hosts.isEmpty())
    }

    @Test
    fun aBoxWhoseIdentitiesAreNotWhatTheyShouldBeIsABadFile() {
        fun open(plain: String): OpenedSecrets {
            val box = BackupCrypto.seal(plain.toByteArray(), pass, SettingsFormat.SECRETS_AAD, fast)
            return SettingsFormat.open(parsed(SettingsFormat.write(snapshot()).text), SealedSecrets(box, 0, 1), pass)
        }
        fun entry(backend: String, name: String, data: String) =
            """{"backend":"$backend","name":"$name","first":true,"data":"${Base64.getEncoder().encodeToString(data.toByteArray())}"}"""
        fun box(vararg entries: String) = """{"hosts":[],"tailnets":[${entries.joinToString(",")}]}"""
        assertTrue(open(box(entry("tailscale", "Tailscale", tailscaleState))) is OpenedSecrets.Opened)
        for (bad in listOf(
            box(entry("netbird", "Netbird", """{"WgPort":1}""")), // no private key
            box(entry("tailscale", "Tailscale", "not json")),
            box(entry("tailscale", "", tailscaleState)),
            """{"hosts":[],"tailnets":{}}""",
            """{"hosts":[],"tailnets":[{"backend":"tailscale","name":"T","first":true,"data":"***"}]}""",
        )) {
            val r = open(bad)
            assertTrue(bad, r is OpenedSecrets.Failed && r.problem.field == "secrets.tailnets")
        }
        // The same account twice.
        assertTrue(open(box(entry("tailscale", "Tailscale", tailscaleState), entry("tailscale", "tailscale", tailscaleState))) is OpenedSecrets.Failed)
        // A backend this version does not know is a newer app's: left out, not a bad file.
        val newer = open(box(entry("wireguard", "Home", "whatever"))) as OpenedSecrets.Opened
        assertTrue(newer.tailnets.isEmpty())
    }

    private fun facts(support: IdentitySupport = IdentitySupport.Yes, active: Boolean = false, present: Boolean? = false) =
        IdentityFacts(support, active, present)

    @Test
    fun anIdentityWhoseTailnetIsActiveIsRefusedAndOnePhoneHoldsALoginForIsNeverOverwritten() {
        val plan = planIdentities(listOf(tsIdentity, nbIdentity)) { if (it === tsIdentity) facts(active = true, present = true) else facts() }
        assertEquals(IdentityStatus.Active, plan[0].status)
        assertEquals(IdentityStatus.Ready, plan[1].status)
        val held = planIdentities(listOf(tsIdentity)) { facts(present = true) }.single()
        assertEquals(IdentityStatus.Present, held.status)
        // A node that cannot say whether it holds one is asked at restore, which refuses an existing one itself.
        assertEquals(IdentityStatus.Ready, planIdentities(listOf(nbIdentity)) { facts(present = null) }.single().status)
    }

    @Test
    fun aBackendThatCannotRestoreSaysWhy() {
        for (gap in IdentityGap.entries) {
            val p = planIdentities(listOf(nbIdentity)) { facts(support = IdentitySupport.No(gap), active = true, present = true) }.single()
            // Not supported beats active: the reason is the one the person can act on.
            assertEquals(IdentityStatus.Unsupported, p.status)
            assertEquals(gap, p.gap)
        }
    }

    @Test
    fun theIdentityRulesNameEachBackendsFile() {
        assertTrue(TailnetIdentityRules.valid("tailscale", tailscaleState.toByteArray()))
        assertFalse(TailnetIdentityRules.valid("tailscale", ByteArray(0)))
        assertFalse(TailnetIdentityRules.valid("tailscale", "[]".toByteArray()))
        assertTrue(TailnetIdentityRules.valid("netbird", netbirdConfig.toByteArray()))
        assertTrue(TailnetIdentityRules.valid("netbird-addon", netbirdConfig.toByteArray()))
        assertFalse(TailnetIdentityRules.valid("netbird", """{"PrivateKey":""}""".toByteArray()))
        assertFalse(TailnetIdentityRules.valid("netbird", tailscaleState.toByteArray()))
        assertFalse(TailnetIdentityRules.valid("wireguard", tailscaleState.toByteArray()))
    }

    @Test
    fun anAccountIsTheSameByItsNameOrBeingTheFirst() {
        val work = TailnetIdentity("tailscale", "Work", first = false, tailscaleState.toByteArray())
        assertTrue(work.sameAccount("tailscale", " work ", false))
        assertFalse(work.sameAccount("netbird", "Work", false))
        assertFalse(work.sameAccount("tailscale", "Home", false))
        // A first account is the backend's first, whatever either calls it.
        assertTrue(tsIdentity.sameAccount("tailscale", "Personal", true))
        assertFalse(tsIdentity.sameAccount("tailscale", "Tailscale", false))
        assertEquals("Tailscale", tsIdentity.label())
        assertEquals("Tailscale · Work", work.label())
    }

    @Test
    fun anIdentityIsNeverPrintedNorCompared() {
        assertFalse(tsIdentity.toString().contains(tailscaleKey))
        assertFalse(nbIdentity.toString().contains(netbirdKey))
        assertEquals(tsIdentity, TailnetIdentity("tailscale", "Tailscale", true, tailscaleState.toByteArray()))
        assertTrue(tsIdentity != TailnetIdentity("tailscale", "Tailscale", true, nbIdentity.data))
    }
}
