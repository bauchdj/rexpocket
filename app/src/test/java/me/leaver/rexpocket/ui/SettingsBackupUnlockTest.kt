package me.leaver.rexpocket.ui

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.leaver.rexpocket.core.AlertPrefs
import me.leaver.rexpocket.core.Appearance
import me.leaver.rexpocket.core.BackgroundHosts
import me.leaver.rexpocket.core.BackupCrypto
import me.leaver.rexpocket.core.ExportedHost
import me.leaver.rexpocket.core.IdentityStatus
import me.leaver.rexpocket.core.ImportAddress
import me.leaver.rexpocket.core.PlannedIdentity
import me.leaver.rexpocket.core.SettingsFormat
import me.leaver.rexpocket.core.SettingsSnapshot
import me.leaver.rexpocket.core.TailnetIdentity
import me.leaver.rexpocket.data.HostStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Unlocking a backup's sealed box while the person moves on: the answer is written only to the
 * preview it was asked for, never back over one that was closed or replaced by another file while
 * the phone was still planning the identities. The identity planning is held open by the test.
 */
@RunWith(AndroidJUnit4::class)
class SettingsBackupUnlockTest {
    private lateinit var app: Application

    // A real scope off the main thread: the unlock hops to Dispatchers.Default and IO anyway, and
    // this test waits on its coroutines by joining them, with no main looper to idle.
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Default)

    private val pass = "correct horse battery"
    private val identity = TailnetIdentity("tailscale", "Tailscale", first = true, """{"_machinekey":"node-key"}""".toByteArray())

    /** The identities the unlock asked to plan, once it got that far. */
    private val asked = CompletableDeferred<List<TailnetIdentity>>()

    /** The plan the test gives back, when it chooses to. */
    private val answer = CompletableDeferred<List<PlannedIdentity>>()

    @Before
    fun clean() {
        app = freshApp()
    }

    @After
    fun stop() {
        scope.cancel()
    }

    private fun backupper(): SettingsBackupper {
        val store = HostStore(app)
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
                )
            },
            write = { true },
            onHostsChanged = {},
            showKeys = {},
            hostList = HostImporter(app, store, scope, onChanged = {}, rexHosts = { null }),
            backgroundMode = { false },
            planRestore = { identities ->
                asked.complete(identities)
                answer.await()
            },
        )
    }

    /** A backup with one SSH host named [host]; with [passphrase], [identities] go in sealed. */
    private fun file(host: String, passphrase: String?, vararg identities: TailnetIdentity): String = SettingsFormat.write(
        SettingsSnapshot(
            hosts = listOf(ExportedHost(host, ImportAddress("me", "$host.example.com", 22, true), null, null)),
            identities = identities.toList(),
        ),
        passphrase = passphrase,
        iterations = BackupCrypto.MIN_ITERATIONS,
    ).text

    /** Reads a sealed backup holding [identity] and unlocks it; returns once the unlock waits on the identity plan. */
    private fun unlocking(b: SettingsBackupper) {
        b.readText(file("agents", pass, identity))
        val preview = b.step.value as BackupStep.Preview
        assertEquals(BackupSecrets.Locked(hosts = 0, tailnets = 1), preview.secrets)
        b.unlock(pass)
        assertEquals(listOf(identity), runBlocking { withTimeout(WAIT_MS) { asked.await() } })
    }

    /** Waits until every coroutine the backup started has finished. */
    private fun settle() = runBlocking { withTimeout(WAIT_MS) { job.children.toList().joinAll() } }

    @Test
    fun anUnlockLeftAloneOpensTheBoxWithThePhonesPlan() {
        val b = backupper()
        unlocking(b)
        val plan = listOf(PlannedIdentity(identity, IdentityStatus.Present))
        answer.complete(plan)
        settle()
        val opened = b.step.value as BackupStep.Preview
        assertEquals(BackupSecrets.Opened(emptyMap(), listOf(identity)), opened.secrets)
        assertEquals(plan, opened.identityPlan)
    }

    @Test
    fun aPreviewClosedWhileTheIdentitiesArePlannedStaysClosed() {
        val b = backupper()
        unlocking(b)
        b.close()
        answer.complete(listOf(PlannedIdentity(identity, IdentityStatus.Ready)))
        settle()
        assertNull(b.step.value)
    }

    @Test
    fun anotherFileReadWhileTheIdentitiesArePlannedKeepsItsOwnPreview() {
        val b = backupper()
        unlocking(b)
        b.readText(file("desk", passphrase = null))
        val other = b.step.value as BackupStep.Preview
        assertEquals(BackupSecrets.None, other.secrets)
        answer.complete(listOf(PlannedIdentity(identity, IdentityStatus.Ready)))
        settle()
        assertSame(other, b.step.value)
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
