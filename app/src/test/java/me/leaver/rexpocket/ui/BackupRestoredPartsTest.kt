package me.leaver.rexpocket.ui

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import me.leaver.rexpocket.alerts.TileStore
import me.leaver.rexpocket.core.AlertPrefs
import me.leaver.rexpocket.core.Appearance
import me.leaver.rexpocket.core.BackgroundHosts
import me.leaver.rexpocket.core.BackgroundKeep
import me.leaver.rexpocket.core.Connectable
import me.leaver.rexpocket.core.ExportedHost
import me.leaver.rexpocket.core.ImportAddress
import me.leaver.rexpocket.core.LaunchTemplate
import me.leaver.rexpocket.core.SettingKey
import me.leaver.rexpocket.core.SettingsFormat
import me.leaver.rexpocket.core.SettingsParse
import me.leaver.rexpocket.core.SettingsSnapshot
import me.leaver.rexpocket.core.TailnetChoices
import me.leaver.rexpocket.core.TailnetPolicy
import me.leaver.rexpocket.core.TileBinding
import me.leaver.rexpocket.data.HostStore
import me.leaver.rexpocket.data.SavedHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The settings backup's quick replies, launch templates, tailnet accounts and tiles on the phone:
 * a file made from the phone's own settings carries them, and a file with them is previewed as
 * changes, never as parts this build leaves behind.
 */
@RunWith(AndroidJUnit4::class)
class BackupRestoredPartsTest {
    private lateinit var app: Application
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val logs = LaunchTemplate("t1", "Logs", directory = "~/logs", command = "tail -f app.log")
    private val host = SavedHost(id = "agents-id", label = "agents", host = "agents.example.com", port = 7297, plaintext = true)

    @Before
    fun clean() {
        app = freshApp()
    }

    @After
    fun stop() {
        scope.cancel()
    }

    private fun backupper(quickReplies: List<String> = listOf("yes", "continue", "/compact")): SettingsBackupper {
        val store = HostStore(app)
        store.saveAll(listOf(host))
        return SettingsBackupper(
            app = app,
            store = store,
            scope = scope,
            read = {
                PhoneSettings(
                    appearance = Appearance(),
                    fontScale = 1f,
                    alertPrefs = AlertPrefs(),
                    backgroundMode = false,
                    filter = HomeFilter.All,
                    activity = ActivityPrefs(),
                    background = BackgroundHosts(),
                    quickReplies = quickReplies,
                    templates = mapOf(host.id to listOf(logs)),
                )
            },
            write = { true },
            onHostsChanged = {},
            showKeys = {},
            hostList = HostImporter(app, store, scope, onChanged = {}, rexHosts = { null }),
            backgroundMode = { false },
        )
    }

    @Test
    fun theSnapshotCarriesTheQuickRepliesTemplatesAndTilesAndParsesBackEqual() {
        TileStore.assign(app, 2, Connectable.host(host.id))
        val snapshot = backupper(listOf("go", "stop")).snapshot(withSecrets = false)
        assertEquals(listOf("go", "stop"), snapshot.quickReplies)
        assertEquals(mapOf("agents" to listOf(logs)), snapshot.templates)
        assertEquals(listOf(TileBinding(2, host = "agents")), snapshot.tiles)

        val parsed = (SettingsFormat.parse(SettingsFormat.write(snapshot).text) as SettingsParse.Parsed).backup
        assertEquals(snapshot.quickReplies, parsed.quickReplies)
        // A parsed template gets a new id: the templates are the same by what they hold.
        fun content(m: Map<String, List<LaunchTemplate>>) = m.mapValues { (_, l) -> l.map { Triple(it.name, it.directory, it.command) } }
        assertEquals(content(snapshot.templates), content(parsed.templates))
        assertEquals(snapshot.tiles, parsed.tiles)
        assertTrue(parsed.notRestored.isEmpty())
    }

    @Test
    fun aFileWithEveryPartIsPreviewedAsChangesAndLeavesNothingBehind() {
        val work = TailnetChoices("tailscale", "Work", first = false, policy = TailnetPolicy(keep = BackgroundKeep.Off))
        val file = SettingsFormat.write(
            SettingsSnapshot(
                hosts = listOf(
                    ExportedHost(
                        "agents", ImportAddress("me", "agents.example.com", 22, true), null, null,
                        fallbacks = listOf(ImportAddress("me", "100.92.1.2", 22, true)), tryOthers = false, tailnetAccount = "Work",
                    ),
                ),
                quickReplies = listOf("ship it"),
                templates = mapOf("agents" to listOf(LaunchTemplate("t9", "Top", command = "htop"))),
                tailnets = listOf(work),
                tiles = listOf(TileBinding(1, host = "agents"), TileBinding(3, tailnet = "tailscale")),
            ),
        ).text
        val b = backupper()
        b.readText(file)
        val preview = b.step.value as BackupStep.Preview
        val keys = preview.changes.map { it.key }
        for (key in listOf(SettingKey.QuickReplies, SettingKey.Templates, SettingKey.TailnetChoices, SettingKey.Tile)) {
            assertTrue("$key is a change", key in keys)
        }
        assertEquals(listOf("Tailscale · Work"), preview.changes.filter { it.key == SettingKey.TailnetChoices }.map { it.host })
        assertEquals(listOf("1", "3"), preview.changes.filter { it.key == SettingKey.Tile }.map { it.host })
        assertTrue(preview.backup.notRestored.isEmpty())
    }
}
