package me.leaver.rexpocket.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.alerts.TileStore
import me.leaver.rexpocket.core.BackgroundKeep
import me.leaver.rexpocket.core.Connectable
import me.leaver.rexpocket.core.ExportedHost
import me.leaver.rexpocket.core.ImportAddress
import me.leaver.rexpocket.core.LaunchTemplate
import me.leaver.rexpocket.core.SettingsFormat
import me.leaver.rexpocket.core.SettingsParse
import me.leaver.rexpocket.core.SettingsSnapshot
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.TailnetChoices
import me.leaver.rexpocket.core.TailnetPolicy
import me.leaver.rexpocket.core.TailnetSetup
import me.leaver.rexpocket.core.TailnetUse
import me.leaver.rexpocket.core.TileBinding
import me.leaver.rexpocket.data.HostStore
import me.leaver.rexpocket.data.LaunchTemplateStore
import me.leaver.rexpocket.data.QuickReplyStore
import me.leaver.rexpocket.data.TailnetPolicyStore
import me.leaver.rexpocket.data.TailnetProfileStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The whole import, not only its preview: stores, account choices, bindings and a fresh export. */
@RunWith(AndroidJUnit4::class)
class BackupApplyTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()
    private val models = ViewModelStore()
    private val policy = TailnetPolicy(TailnetUse.WhenNeeded, lingerMs = null, keep = BackgroundKeep.Always, notify = false)
    private val firstPolicy = TailnetPolicy(keep = BackgroundKeep.Off)
    private lateinit var app: Application

    @After
    fun stop() = compose.runOnUiThread { models.clear() }

    private fun assertApplied(file: String) {
        app = freshApp()
        val model = launchedModel(compose, app, models)
        compose.runOnUiThread {
            model.settingsBackup.readText(file)
            val preview = model.settingsBackup.step.value as BackupStep.Preview
            assertTrue(preview.backup.notRestored.isEmpty())
            model.settingsBackup.apply()
        }
        compose.awaitThat { model.settingsBackup.step.value == null }
        val connections = Connections.of(app)
        val work = connections.findAccount(TailnetBackend.Tailscale, "Work", first = false)!!
        val first = connections.findAccount(TailnetBackend.Tailscale, "Tailscale", first = true)!!
        assertEquals(work, connections.accountOf(TailnetBackend.Tailscale))
        assertEquals(work, TailnetProfileStore(app).read().activeOf(TailnetBackend.Tailscale).id)
        assertEquals(policy, connections.control.policies.value.of(work))
        assertEquals(policy, TailnetPolicyStore(app).read().of(work))
        assertEquals(firstPolicy, connections.control.policies.value.of(first))
        assertEquals(firstPolicy, TailnetPolicyStore(app).read().of(first))
        assertEquals("queue-phone", HostStore(app).tailscale().hostname)
        assertFalse(HostStore(app).tailscale().enabled)

        val host = HostStore(app).list().single()
        assertEquals("studio", host.label)
        assertEquals(listOf("wss://100.92.1.2:443"), host.fallbacks)
        assertFalse(host.tryOthers)
        assertEquals(work, host.tailnetProfile)
        assertEquals(listOf("ship it", "/compact"), model.quickReplies.value.items)
        assertEquals(model.quickReplies.value, QuickReplyStore(app).get())
        fun content(items: List<LaunchTemplate>) = items.map { Triple(it.name, it.directory, it.command) }
        val templates = listOf(Triple("Logs", "~/logs", "tail -f app.log"))
        assertEquals(templates, content(model.launchTemplates.value.getValue(host.id)))
        assertEquals(templates, content(LaunchTemplateStore(app).all().getValue(host.id)))
        assertEquals(Connectable.host(host.id), TileStore(app).all()[0])
        assertEquals(Connectable.tailnet("tailscale"), TileStore(app).all()[2])

        compose.runOnUiThread {
            val snapshot = model.settingsBackup.snapshot(withSecrets = false)
            val parsed = (SettingsFormat.parse(SettingsFormat.write(snapshot).text) as SettingsParse.Parsed).backup
            assertEquals(listOf("ship it", "/compact"), parsed.quickReplies)
            assertEquals(templates, content(parsed.templates.getValue("studio")))
            assertEquals(listOf(TileBinding(1, host = "studio"), TileBinding(3, tailnet = "tailscale")), parsed.tiles)
            assertEquals(policy, parsed.tailnets!!.single { it.account == "Work" }.policy)
            assertEquals("queue-phone", parsed.tailnets!!.single { it.account == "Work" }.setup!!.hostname)
            assertEquals("Work", parsed.hosts.single().tailnetAccount)
            assertEquals(false, parsed.hosts.single().tryOthers)
            assertEquals(listOf(ImportAddress(null, "100.92.1.2", 443, false)), parsed.hosts.single().fallbacks)
        }
    }

    @Test
    fun aQueueBackupAppliesEveryPartAndExportsTheRestoredAccountChoices() = assertApplied(
        SettingsFormat.write(
            SettingsSnapshot(
                hosts = listOf(ExportedHost("studio", ImportAddress(null, "studio.example.ts.net", 443, false), null, null,
                    fallbacks = listOf(ImportAddress(null, "100.92.1.2", 443, false)), tryOthers = false, tailnetAccount = "Work")),
                quickReplies = listOf("ship it", "/compact"),
                templates = mapOf("studio" to listOf(LaunchTemplate("logs", "Logs", "~/logs", "tail -f app.log"))),
                tailnets = listOf(
                    TailnetChoices("tailscale", "Tailscale", first = true, policy = firstPolicy),
                    TailnetChoices("tailscale", "Work", first = false, policy = policy, setup = TailnetSetup("queue-phone", joined = true)),
                ),
                tiles = listOf(TileBinding(1, host = "studio"), TileBinding(3, tailnet = "tailscale")),
            ),
        ).text,
    )

    @Test
    fun aReleaseFormatBackupAppliesEveryPartIncludingTheNamedAccountPolicy() = assertApplied(
        """{
          "format":"rexpocket-settings/1",
          "hosts":{"format":"rexpocket-hosts/1","hosts":[{
            "name":"studio","dnsUri":"wss://studio.example.ts.net:443","uri":null,
            "otherUris":["wss://100.92.1.2:443"],"tryOthers":false,"tailnetAccount":"Work"
          }]},
          "quickReplies":["ship it","/compact"],
          "templates":[{"host":"studio","name":"Logs","directory":"~/logs","command":"tail -f app.log"}],
          "tailnets":{"accounts":[
            {"backend":"tailscale","name":"Tailscale","first":true,"use":"open","keep":"off","notify":true},
            {"backend":"tailscale","name":"Work","first":false,"use":"needed","stopAfterMs":null,"keep":"always","notify":false,
             "setup":{"hostname":"queue-phone","joined":true}}
          ]},
          "tiles":[{"slot":1,"host":"studio"},{"slot":3,"tailnet":"tailscale"}]
        }""".trimIndent(),
    )
}
