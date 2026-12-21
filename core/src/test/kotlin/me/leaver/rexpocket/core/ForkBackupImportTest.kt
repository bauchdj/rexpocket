package me.leaver.rexpocket.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * A backup written by the fork build that first made `rexpocket-settings/1` holds more than this
 * build has settings for. It still imports: what this build has a setting for - quick replies,
 * launch templates, tailnet accounts and their join setup, tiles, each host's other addresses,
 * Try other addresses and account - is restored as the fork meant it, and what it lacks (per-host
 * alert kinds, folded hosts) is read, ignored, and named in [SettingsBackup.notRestored]. Its sealed
 * tailnet identities are restored.
 */
class ForkBackupImportTest {
    private val fp = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(ByteArray(32) { 1 })
    private val key = SshKeys.generate("rexpocket:agents")

    private val forkIdentity = """{"_machinekey":"abc"}""".toByteArray()

    private fun forkFile(sealed: Boolean = false): String {
        val root = JSONObject()
            .put("format", "rexpocket-settings/1")
            .put("appearance", JSONObject().put("app", "dark").put("terminal", "light").put("text", "130"))
            .put("terminal", JSONObject().put("fontScale", 1.25).put("font", "jetbrains-nerd"))
            .put("keyBar", forkKeyBar())
            .put("gestures", JSONObject().put("tap", "toggle").put("doubleTap", "nothing").put("longPress", "full_screen").put("waitForDoubleTap", true).put("doubleTapMs", 250).put("longPressMs", 700))
            .put("security", JSONObject().put("lock", true).put("lockAfterSeconds", 300).put("blockScreenshots", true))
            .put(
                "notifications",
                JSONObject().put("waiting", true).put("failed", false).put("done", true).put("messages", false).put("bells", true).put("vibrate", false).put("progress", true),
            )
            .put(
                "background",
                JSONObject().put("enabled", true).put(
                    "hosts",
                    JSONArray()
                        .put(
                            JSONObject().put("name", "agents").put("stay", true).put("always", true).put("notify", false)
                                .put("events", JSONObject().put("Bell", true).put("Finished", false))
                                .put("mutedTabs", JSONArray().put("@3")),
                        )
                        .put(JSONObject().put("name", "Desk mac").put("stay", false).put("always", false).put("notify", true).put("events", JSONObject()).put("mutedTabs", JSONArray())),
                ),
            )
            .put(
                "home",
                JSONObject().put("filter", "Activity").put("reopenLastTab", true).put("activityBySession", true).put("includeIdle", true)
                    .put("hostOrder", JSONArray().put("studio").put("agents").put("Desk mac"))
                    .put("folded", JSONArray().put("Desk mac")).put("unfolded", JSONArray().put("agents")),
            )
            .put(
                "hosts",
                JSONObject().put("format", "rexpocket-hosts/1").put(
                    "hosts",
                    JSONArray()
                        .put(
                            JSONObject().put("name", "agents").put("uri", "ssh://me@100.92.1.2:22").put("dnsUri", "ssh://me@agents.example.com:22")
                                .put("otherUris", JSONArray().put("ssh://me@100.92.1.2:22").put("ssh://me@agents.local:2222"))
                                .put("tryOthers", false).put("hostKeyFingerprint", fp).put("keyComment", "rexpocket:agents"),
                        )
                        .put(JSONObject().put("name", "Desk mac").put("uri", JSONObject.NULL).put("dnsUri", "ws://desk.local:7297").put("hostKeyFingerprint", JSONObject.NULL).put("keyComment", JSONObject.NULL))
                        .put(
                            JSONObject().put("name", "studio").put("uri", JSONObject.NULL).put("dnsUri", "wss://studio.example.ts.net:443")
                                .put("hostKeyFingerprint", JSONObject.NULL).put("keyComment", JSONObject.NULL).put("tailnetAccount", "Work"),
                        ),
                ),
            )
            .put("quickReplies", JSONArray().put("yes").put("/compact"))
            .put(
                "tailnets",
                JSONObject().put(
                    "accounts",
                    JSONArray().put(
                        JSONObject().put("backend", "tailscale").put("name", "Work").put("first", true)
                            .put("use", "needed").put("stopAfterMs", JSONObject.NULL).put("keep", "always").put("notify", false)
                            .put("setup", JSONObject().put("hostname", "pixel").put("joined", true)),
                    ),
                ),
            )
            .put("tiles", JSONArray().put(JSONObject().put("slot", 1).put("host", "agents")).put(JSONObject().put("slot", 2).put("tailnet", "tailscale")))
            .put("templates", JSONArray().put(JSONObject().put("host", "agents").put("name", "api").put("directory", "~/src/api").put("command", "claude")))
        if (sealed) {
            val plain = JSONObject()
                .put("tailnets", JSONArray().put(JSONObject().put("backend", "tailscale").put("name", "Work").put("first", true).put("data", BackupCrypto.b64(forkIdentity))))
                .put("hosts", JSONArray().put(JSONObject().put("name", "agents").put("password", JSONObject.NULL).put("privateKey", key.privateKey).put("passphrase", JSONObject.NULL)))
                .toString().toByteArray(Charsets.UTF_8)
            val box = BackupCrypto.seal(plain, "correct horse battery", SettingsFormat.SECRETS_AAD, BackupCrypto.MIN_ITERATIONS)
            root.put(
                "secrets",
                JSONObject().put("kdf", BackupCrypto.KDF).put("iterations", box.iterations).put("salt", BackupCrypto.b64(box.salt))
                    .put("cipher", BackupCrypto.CIPHER).put("nonce", BackupCrypto.b64(box.nonce)).put("hosts", 1).put("tailnets", 1)
                    .put("data", BackupCrypto.b64(box.data)),
            )
        }
        return root.toString(2)
    }

    /** The bar as the fork stores it: its prompt composer and quick replies panel are keys this build does not have. */
    private fun forkKeyBar(): JSONObject {
        val a = KeyArrangement().moveTo(BarKey.Tab, 0).remove(BarKey.Slash)
        val order = a.storedOrder().split(',') + listOf("compose", "quick_replies")
        return JSONObject().put("always", true).put("ctrlC", "hold")
            .put("order", JSONArray(order))
            .put("hidden", JSONArray(a.storedHidden().split(',').filter { it.isNotEmpty() }))
            .put("groups", JSONArray().put(JSONObject().put("id", "fn").put("name", "Fn").put("keys", JSONArray(a.storedGroupKeys("fn").split(',').filter { it.isNotEmpty() }))))
    }

    private fun parsed(text: String): SettingsBackup = when (val p = SettingsFormat.parse(text)) {
        is SettingsParse.Parsed -> p.backup
        is SettingsParse.Failed -> throw AssertionError("refused: ${p.problem}")
    }

    @Test
    fun aForkBackupImportsAndRestoresWhatThisBuildHasSettingsFor() {
        val b = parsed(forkFile())
        assertEquals(Appearance(AppTheme.Dark, TerminalColors.Light, AppTextSize.Large), b.appearance)
        assertEquals(1.25f, b.terminalFontScale!!, 0.0001f)
        assertEquals("jetbrains-nerd", b.terminalFont)
        // The fork's on kept the bar with a desk keyboard.
        assertEquals(KeyBarMode.Always, b.keyBar!!.mode)
        assertEquals(false, b.keyBar!!.deskHides)
        assertEquals(CtrlCKey.Hold, b.keyBar!!.ctrlC)
        assertEquals(
            GestureSettings(TapAction.Toggle, DoubleTapAction.Nothing, LongPressAction.FullScreen, waitForDoubleTap = true, doubleTapMs = 250, longPressMs = 700),
            b.gestures,
        )
        assertEquals(SecurityPrefs(lock = true, lockAfterSeconds = 300, blockScreenshots = true), b.security)
        assertEquals(AlertPrefs(waiting = true, failed = false, done = true, messages = false, bells = true, vibrate = false, progress = true), b.notifications)
        assertEquals(true, b.backgroundMode)
        assertEquals(HomePrefs("Activity", activityBySession = true, includeIdle = true, hostOrder = listOf("studio", "agents", "Desk mac"), reopenLastTab = true), b.home)
        assertEquals(HostBackground(stay = true, always = true, muted = setOf("@3")), b.hostBackground["agents"])
        assertEquals(HostBackground(stay = false), b.hostBackground["Desk mac"])

        assertEquals(listOf("agents", "Desk mac", "studio"), b.hosts.map { it.name })
        val agents = b.hosts[0]
        assertEquals(ImportAddress("me", "agents.example.com", 22, true), agents.address)
        assertEquals(fp, agents.fingerprint)
        assertEquals("rexpocket:agents", agents.keyComment)
        assertEquals(ImportAddress(null, "desk.local", 7297, true), b.hosts[1].address)
        assertTrue(b.hosts[2].address.sameAs(ImportAddress(null, "studio.example.ts.net", 443, false)))
        assertEquals(null, b.secrets)
    }

    @Test
    fun theKeyBarKeepsTheKeysOfTheForkThisBuildLacks() {
        val arrangement = parsed(forkFile()).keyBar!!.arrangement!!
        val stored = arrangement.storedOrder().split(',')
        // Kept where they were stored, so writing the bar back loses nothing; neither is drawn or listed.
        assertTrue("quick_replies" in stored)
        assertEquals(emptyList<BarKey>(), Pill.entries.flatMap { arrangement.listed(it) }.filterIsInstance<BarKey.Unknown>())
        val plain = KeyArrangement().moveTo(BarKey.Tab, 0).remove(BarKey.Slash)
        for (pill in Pill.entries) assertEquals(plain.listed(pill), arrangement.listed(pill))
    }

    @Test
    fun whatThisBuildLacksIsNamedNotLost() {
        assertEquals(listOf(NotRestored.HostAlerts, NotRestored.HomeFolds), parsed(forkFile()).notRestored)
    }

    @Test
    fun everyPartTheForkWroteIsInTheParsedBackup() {
        val b = parsed(forkFile())
        assertEquals(listOf("yes", "/compact"), b.quickReplies)
        assertEquals(listOf("agents"), b.templates.keys.toList())
        assertEquals(
            listOf(Triple("api", "~/src/api", "claude")),
            b.templates.getValue("agents").map { Triple(it.name, it.directory, it.command) },
        )
        val account = TailnetChoices(
            "tailscale", "Work", first = true,
            TailnetPolicy(TailnetUse.WhenNeeded, lingerMs = null, keep = BackgroundKeep.Always, notify = false),
            TailnetSetup("pixel", "", joined = true),
        )
        assertEquals(listOf(account), b.tailnets)
        assertEquals(listOf(TileBinding(1, host = "agents"), TileBinding(2, tailnet = "tailscale")), b.tiles)
        val agents = b.hosts.single { it.name == "agents" }
        assertEquals(listOf(ImportAddress("me", "100.92.1.2", 22, true), ImportAddress("me", "agents.local", 2222, true)), agents.fallbacks)
        assertEquals(false, agents.tryOthers)
        assertEquals("Work", b.hosts.single { it.name == "studio" }.tailnetAccount)
    }

    @Test
    fun aBackupWithEveryPartWrittenHereParsesBackEqual() {
        val b = parsed(forkFile())
        val snapshot = SettingsSnapshot(
            hosts = b.hosts.map {
                ExportedHost(it.name, it.address, it.fingerprint, it.keyComment, it.fallbacks, it.tryOthers ?: true, it.tailnetAccount)
            },
            quickReplies = b.quickReplies,
            templates = b.templates,
            tailnets = b.tailnets,
            tiles = b.tiles,
        )
        val back = parsed(SettingsFormat.write(snapshot).text)
        assertEquals(b.quickReplies, back.quickReplies)
        assertEquals(b.tailnets, back.tailnets)
        assertEquals(b.tiles, back.tiles)
        assertEquals(
            b.templates.mapValues { (_, l) -> l.map { Triple(it.name, it.directory, it.command) } },
            back.templates.mapValues { (_, l) -> l.map { Triple(it.name, it.directory, it.command) } },
        )
        assertEquals(b.hosts.map { it.name to it.fallbacks }, back.hosts.map { it.name to it.fallbacks })
        assertEquals(b.hosts.map { it.name to it.tailnetAccount }, back.hosts.map { it.name to it.tailnetAccount })
        assertEquals(false, back.hosts.single { it.name == "agents" }.tryOthers)
    }

    @Test
    fun aSealedForkBoxOpensForItsSshCredentialsAndItsIdentities() {
        val b = parsed(forkFile(sealed = true))
        assertEquals(1, b.secrets!!.hosts)
        assertEquals(1, b.secrets!!.tailnets)
        // The identity is restored, so the file does not name it as left behind.
        assertEquals(listOf(NotRestored.HostAlerts, NotRestored.HomeFolds), b.notRestored)
        val opened = SettingsFormat.open(b, b.secrets!!, "correct horse battery") as OpenedSecrets.Opened
        assertEquals(key.privateKey, opened.hosts.getValue("agents").privateKey)
        assertEquals(listOf(TailnetIdentity("tailscale", "Work", true, forkIdentity)), opened.tailnets)
    }

    @Test
    fun ourExportIsOneTheForkReadsBack() {
        // Same format and field names; the fork's per-host extras are absent, which its reader takes as defaults.
        val snapshot = SettingsSnapshot(
            appearance = Appearance(AppTheme.Dark, TerminalColors.Light, AppTextSize.Large),
            hosts = listOf(ExportedHost("agents", ImportAddress("me", "agents.example.com", 22, true), fp, "rexpocket:agents")),
            hostBackground = mapOf("agents" to HostBackground(stay = true, always = true, muted = setOf("@3"))),
            home = HomePrefs("Activity", hostOrder = listOf("agents")),
        )
        val root = JSONObject(SettingsFormat.write(snapshot).text)
        assertEquals("rexpocket-settings/1", root.getString("format"))
        assertEquals("dark", root.getJSONObject("appearance").getString("app"))
        assertEquals("light", root.getJSONObject("appearance").getString("terminal"))
        assertEquals("130", root.getJSONObject("appearance").getString("text"))
        val host = root.getJSONObject("background").getJSONArray("hosts").getJSONObject(0)
        assertEquals(setOf("name", "stay", "always", "mutedTabs"), host.keys().asSequence().toSet())
        assertEquals("rexpocket-hosts/1", root.getJSONObject("hosts").getString("format"))
    }
}
