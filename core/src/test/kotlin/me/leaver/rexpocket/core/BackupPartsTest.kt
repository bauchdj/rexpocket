package me.leaver.rexpocket.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The parts of a settings backup beyond the first version's - the key bar, the gestures, the
 * terminal font and Security - written and read back the same, and a file from before them still
 * read as it was.
 */
class BackupPartsTest {
    private val ssh = ExportedHost("agents", ImportAddress("me", "agents.example.com", 22, true), null, null)

    /** A bar nobody has by default: a key moved, one taken off, Shift put on, the palette in the key pill, a group of its own. */
    private val arrangement = KeyArrangement()
        .moveTo(BarKey.Tab, 0)
        .remove(BarKey.Slash)
        .add(BarKey.Shift, Pill.Keys)
        .add(BarKey.CommandPalette, Pill.Keys)
        .addGroup("Git")
        .let { a -> a.addToGroup(a.groups.last().id, BarKey.Escape).addToGroup(a.groups.last().id, BarKey.Tab) }
        .addPreset(KeyPreset.entries.first { it != KeyPreset.Fn })

    private val gestures = GestureSettings(
        tap = TapAction.Toggle,
        doubleTap = DoubleTapAction.Nothing,
        longPress = LongPressAction.FullScreen,
        waitForDoubleTap = true,
        doubleTapMs = 250,
        longPressMs = 700,
    )

    private val snapshot = SettingsSnapshot(
        terminalFontScale = 1.1f,
        terminalFont = "jetbrains-nerd",
        keyBar = KeyBarPrefs(mode = KeyBarMode.Keyboard, deskHides = false, ctrlC = CtrlCKey.Hold, arrangement = arrangement),
        gestures = gestures,
        security = SecurityPrefs(lock = true, lockAfterSeconds = 300, blockScreenshots = true),
        hosts = listOf(ssh),
    )

    private fun parsed(text: String): SettingsBackup = when (val p = SettingsFormat.parse(text)) {
        is SettingsParse.Parsed -> p.backup
        is SettingsParse.Failed -> throw AssertionError("refused: ${p.problem}")
    }

    private fun problem(text: String): SettingsProblem = when (val p = SettingsFormat.parse(text)) {
        is SettingsParse.Parsed -> throw AssertionError("expected a refusal")
        is SettingsParse.Failed -> p.problem
    }

    @Test
    fun thePartsRoundTrip() {
        val b = parsed(SettingsFormat.write(snapshot).text)
        assertEquals("jetbrains-nerd", b.terminalFont)
        assertEquals(KeyBarMode.Keyboard, b.keyBar!!.mode)
        assertEquals(false, b.keyBar!!.deskHides)
        assertEquals(CtrlCKey.Hold, b.keyBar!!.ctrlC)
        assertEquals(arrangement, b.keyBar!!.arrangement)
        assertEquals(gestures, b.gestures)
        assertEquals(SecurityPrefs(lock = true, lockAfterSeconds = 300, blockScreenshots = true), b.security)

        // Read back onto the phone it came from, none of them is a change.
        val current = CurrentSettings(
            terminalFontScale = 1.1f,
            terminalFont = "jetbrains-nerd",
            keyBarMode = KeyBarMode.Keyboard,
            keyBarDeskHides = false,
            ctrlC = CtrlCKey.Hold,
            keyArrangement = arrangement,
            gestures = gestures,
            security = SecurityPrefs(lock = true, lockAfterSeconds = 300, blockScreenshots = true),
        )
        assertEquals(emptyList<SettingChange>(), settingChanges(b, current, ImportPlan(emptyList())))
        // Onto a fresh phone, each is.
        val keys = settingChanges(b, CurrentSettings(), ImportPlan(emptyList())).map { it.key }.toSet()
        assertTrue(
            keys.containsAll(
                listOf(
                    SettingKey.TerminalFont, SettingKey.KeyBarMode, SettingKey.KeyBarDeskHides, SettingKey.CtrlC, SettingKey.KeyArrangement,
                    SettingKey.Gestures, SettingKey.AppLock, SettingKey.LockAfter, SettingKey.BlockScreenshots,
                ),
            ),
        )
    }

    @Test
    fun theDefaultsRoundTripToo() {
        val defaults = SettingsSnapshot(
            terminalFont = "system",
            keyBar = KeyBarPrefs(mode = KeyBarMode.Always, deskHides = true, ctrlC = CtrlCKey.Tap, arrangement = KeyArrangement()),
            gestures = GestureSettings(),
            security = SecurityPrefs(),
        )
        val b = parsed(SettingsFormat.write(defaults).text)
        assertEquals(KeyArrangement(), b.keyBar!!.arrangement)
        assertEquals(GestureSettings(), b.gestures)
        assertEquals(SecurityPrefs(), b.security)
        assertEquals(emptyList<SettingChange>(), settingChanges(b, CurrentSettings(), ImportPlan(emptyList())))
    }

    /**
     * Each pill's keys are written apart, the one order and the hidden keys beside them for an older
     * build; a file from before the pills has the order alone, split as the build that wrote it drew it.
     */
    @Test
    fun eachPillIsWrittenApartAndAFileOfOneOrderStillReads() {
        val keyBar = JSONObject(SettingsFormat.write(snapshot).text).getJSONObject("keyBar")
        val pills = keyBar.getJSONObject("pills")
        for (pill in Pill.entries) {
            val names = pills.getJSONArray(pill.name.lowercase()).let { a -> List(a.length()) { a.getString(it) } }
            assertEquals(pill.name, arrangement.order(pill).map { it.pref }, names)
        }
        assertEquals("compose_input", pills.getJSONArray("left").getString(0))
        assertEquals(arrangement.storedOrder(), keyBar.getJSONArray("order").let { a -> List(a.length()) { a.getString(it) } }.joinToString(","))

        val root = JSONObject(SettingsFormat.write(snapshot).text)
        root.getJSONObject("keyBar").remove("pills")
        val old = parsed(root.toString()).keyBar!!.arrangement!!
        // The palette, named in the order after the key pill's first keys, goes back to the left pill as an older build drew it.
        assertEquals(listOf(BarKey.ComposeInput, BarKey.CommandPalette), old.left)
        assertEquals(arrangement.keys - BarKey.CommandPalette, old.keys)
        assertEquals(arrangement.rest, old.rest)
        assertEquals(arrangement.groups, old.groups)
    }

    private val multi = ExportedHost(
        "agents", ImportAddress("me", "agents.example.com", 22, true), null, null,
        fallbacks = listOf(ImportAddress("me", "100.92.1.2", 22, true), ImportAddress("me", "agents.local", 2222, true)),
        tryOthers = false,
    )
    private val onTailnet = ExportedHost(
        "studio", ImportAddress(null, "studio.example.ts.net", 443, plaintext = false), null, null,
        fallbacks = listOf(ImportAddress(null, "100.100.1.2", 7297, plaintext = true)), tailnetAccount = "Work",
    )

    @Test
    fun eachHostKeepsAllItsOtherAddressesInOrderTryOthersAndItsAccount() {
        val b = parsed(SettingsFormat.write(SettingsSnapshot(hosts = listOf(multi, onTailnet))).text)
        val agents = b.hosts.single { it.name == "agents" }
        assertEquals(multi.fallbacks, agents.fallbacks)
        assertEquals(false, agents.tryOthers)
        assertNull(agents.tailnetAccount)
        val studio = b.hosts.single { it.name == "studio" }
        assertEquals(onTailnet.fallbacks.map { it.toString() }, studio.fallbacks.map { it.toString() })
        assertEquals(true, studio.tryOthers)
        assertEquals("Work", studio.tailnetAccount)

        // The phone that wrote it sees every host as it is.
        val phone = listOf(
            KnownHost("1", "agents", multi.address, null, true, multi.fallbacks, tryOthers = false),
            KnownHost("2", "studio", onTailnet.address, null, true, onTailnet.fallbacks, tailnetAccount = "work"),
        )
        val plan = (ImportPlan.of(HostImportParse.Parsed(b.hosts), phone) as HostImportPlan.Planned).plan
        assertEquals(listOf(ImportStatus.Unchanged, ImportStatus.Unchanged), plan.hosts.map { it.status })

        // A phone whose agents has the addresses the other way round and tries them, and whose studio follows the active account.
        val other = listOf(
            KnownHost("1", "agents", multi.address, null, true, multi.fallbacks.reversed(), tryOthers = true),
            KnownHost("2", "studio", onTailnet.address, null, true, onTailnet.fallbacks),
        )
        val changed = (ImportPlan.of(HostImportParse.Parsed(b.hosts), other) as HostImportPlan.Planned).plan
        assertEquals(listOf(ImportField.Fallbacks, ImportField.TryOthers), changed.hosts[0].changes.map { it.field })
        assertEquals(listOf(ImportField.TailnetAccount), changed.hosts[1].changes.map { it.field })
        assertEquals("Work", changed.hosts[1].changes.single().new)
    }

    @Test
    fun aHostWithOtherAddressesIsNoLongerReportedAsLeftBehind() {
        val b = parsed(SettingsFormat.write(SettingsSnapshot(hosts = listOf(multi, onTailnet))).text)
        assertTrue(b.notRestored.isEmpty())
    }

    /** A backup as an early build wrote it: no key bar, gestures or Security, and hosts with `uri` alone. */
    @Test
    fun aBackupFromBeforeThePartsStillLoads() {
        val old = """
            {
              "format": "rexpocket-settings/1",
              "appearance": { "app": "dark", "terminal": "app", "text": "115" },
              "terminal": { "fontScale": 1.2 },
              "notifications": { "waiting": true, "failed": true, "done": true, "messages": true, "bells": false, "vibrate": true },
              "background": { "enabled": false },
              "home": { "filter": "NeedsYou", "hostOrder": ["agents", "Desk mac"] },
              "hosts": {
                "format": "rexpocket-hosts/1",
                "hosts": [
                  { "name": "agents", "uri": "ssh://me@100.92.1.2:22", "dnsUri": "ssh://me@agents.example.ts.net:22", "hostKeyFingerprint": null, "keyComment": "rexpocket:agents" },
                  { "name": "Desk mac", "uri": null, "dnsUri": "ws://desk.local:7297", "hostKeyFingerprint": null, "keyComment": null }
                ]
              }
            }
        """.trimIndent()
        val b = parsed(old)
        assertEquals(1.2f, b.terminalFontScale!!, 0.0001f)
        assertNull(b.terminalFont)
        assertNull(b.keyBar)
        assertNull(b.gestures)
        assertNull(b.security)
        assertEquals(listOf(ImportAddress("me", "100.92.1.2", 22, true)), b.hosts[0].fallbacks)
        assertTrue(b.notRestored.isEmpty())
        // A file without the later parts changes none of them.
        val keys = settingChanges(b, CurrentSettings(keyBarMode = KeyBarMode.Never, keyBarDeskHides = false, gestures = gestures), ImportPlan(emptyList())).map { it.key }
        assertFalse(SettingKey.Gestures in keys || SettingKey.KeyBarMode in keys || SettingKey.KeyBarDeskHides in keys || SettingKey.AppLock in keys || SettingKey.TerminalFont in keys)
    }

    @Test
    fun aKeyANewerAppAddedIsKeptAndABadValueIsRefused() {
        val root = JSONObject(SettingsFormat.write(snapshot).text)
        root.getJSONObject("keyBar").getJSONObject("pills").getJSONArray("keys").put("teleport")
        val b = parsed(root.toString())
        // The key is kept where it was stored but is neither listed nor drawn: the bar is the same.
        assertTrue(b.keyBar!!.arrangement!!.storedPill(Pill.Keys).split(',').contains("teleport"))
        for (pill in Pill.entries) assertEquals(arrangement.listed(pill), b.keyBar!!.arrangement!!.listed(pill))

        fun with(edit: JSONObject.() -> Unit): SettingsProblem = problem(JSONObject(SettingsFormat.write(snapshot).text).apply(edit).toString())
        assertEquals("keyBar.ctrlC", with { getJSONObject("keyBar").put("ctrlC", "hidden") }.field)
        assertEquals("keyBar.always", with { getJSONObject("keyBar").put("always", "yes") }.field)
        assertEquals("keyBar.mode", with { getJSONObject("keyBar").put("mode", "sometimes") }.field)
        assertEquals("keyBar.deskHides", with { getJSONObject("keyBar").put("deskHides", "yes") }.field)
        assertEquals("keyBar.pills", with { getJSONObject("keyBar").put("pills", "left") }.field)
        assertEquals("keyBar.pills.rest", with { getJSONObject("keyBar").getJSONObject("pills").put("rest", "keyboard") }.field)
        assertEquals("keyBar.groups[1].id", with { getJSONObject("keyBar").getJSONArray("groups").getJSONObject(0).put("id", "Not An Id") }.field)
        assertEquals("keyBar.order[1]", with { getJSONObject("keyBar").put("order", JSONArray().put(5)) }.field)
        assertEquals("gestures.tap", with { getJSONObject("gestures").put("tap", "spin") }.field)
        assertEquals("gestures.doubleTapMs", with { getJSONObject("gestures").put("doubleTapMs", 5) }.field)
        assertEquals("security.lockAfterSeconds", with { getJSONObject("security").put("lockAfterSeconds", 42) }.field)
        assertEquals("security.lock", with { getJSONObject("security").put("lock", 1) }.field)
        assertEquals("terminal.font", with { getJSONObject("terminal").put("font", "../../etc") }.field)
    }

    @Test
    fun theKeyBarSettingsAreWrittenWithTheSwitchBeforeThemAndAnOlderFilesSwitchStillReads() {
        for (mode in KeyBarMode.entries) for (deskHides in listOf(false, true)) {
            val text = SettingsFormat.write(SettingsSnapshot(keyBar = KeyBarPrefs(mode = mode, deskHides = deskHides))).text
            val keyBar = JSONObject(text).getJSONObject("keyBar")
            assertEquals(mode.pref, keyBar.getString("mode"))
            assertEquals(deskHides, keyBar.getBoolean("deskHides"))
            // What an older build reads: on for always.
            assertEquals(mode == KeyBarMode.Always, keyBar.getBoolean("always"))
            assertEquals(KeyBarPrefs(mode = mode, deskHides = deskHides), parsed(text).keyBar)
        }
        fun older(always: Boolean?): KeyBarPrefs {
            val keyBar = JSONObject()
            always?.let { keyBar.put("always", it) }
            return parsed(JSONObject().put("format", SettingsFormat.FORMAT).put("keyBar", keyBar).toString()).keyBar!!
        }
        // The old line's off only let a desk keyboard hide the bar; on (0.3.10's "Always shown") kept it.
        assertEquals(KeyBarPrefs(mode = KeyBarMode.Always, deskHides = true), older(always = false))
        assertEquals(KeyBarPrefs(mode = KeyBarMode.Always, deskHides = false), older(always = true))
        // No switch at all leaves the phone's as they are.
        assertEquals(KeyBarPrefs(), older(always = null))
    }

    @Test
    fun anExportSaysWhyEachHostWasLeftOut() {
        val hosts = listOf(
            ExportedHost("agents", ImportAddress("me", "a.example.com", 22, true), null, null),
            ExportedHost("Agents", ImportAddress("me", "b.example.com", 22, true), null, null),
            ExportedHost("My Mac", ImportAddress("me", "mac.example.com", 22, true), null, null),
            ExportedHost("desk", ImportAddress(null, "desk.local", 7297, true), null, null),
        )
        val list = HostListFormat.write(hosts)
        assertEquals(listOf("agents"), list.written)
        assertEquals(HostListExport.Reason.SameName, list.reasons["Agents"])
        assertEquals(HostListExport.Reason.BadName, list.reasons["My Mac"])
        assertEquals(HostListExport.Reason.NotSsh, list.reasons["desk"])
        // A backup takes Rex ports and Rex's names: only the second "agents" is left out, and says so.
        val backup = SettingsFormat.write(SettingsSnapshot(hosts = hosts))
        assertEquals(listOf("agents", "My Mac", "desk"), backup.hosts)
        assertEquals(listOf("Agents"), backup.left)
        assertEquals(HostListExport.Reason.SameName, backup.reasons["Agents"])
    }

    @Test
    fun theFileCarriesNoSecretOfThePhone() {
        val text = SettingsFormat.write(snapshot).text
        for (word in listOf("authKey", "setupKey", "nodeKey", "PRIVATE", "password")) assertFalse(word, text.contains(word, ignoreCase = true))
    }
}
