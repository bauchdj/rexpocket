package me.leaver.rexpocket.ui

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.alerts.Alerts
import me.leaver.rexpocket.core.AlertPrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * A tab's progress bar (OSC 9;4) as an Android notification while the app is away, when
 * Notifications › Progress is on: the whole app's view model connected to ScriptedRex, its desk's
 * program reporting. See notifications.md.
 */
@RunWith(AndroidJUnit4::class)
class ProgressNotificationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val desk = RexOnDesk(listOf("build"))
    private lateinit var app: Application
    private lateinit var model: RexViewModel
    private val sid get() = desk.ids[0]
    private val manager get() = app.getSystemService(NotificationManager::class.java)

    /** The desk's first pane and its tab, with the app connected to the desk and alerts on. */
    private fun start(prefs: AlertPrefs): Pair<String, String> {
        app = freshApp()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val store = desk.saveFor(app)
        store.setConnectedHosts(listOf(desk.host.id))
        model = launchedModel(compose, app)
        compose.runOnUiThread {
            model.setAlertPrefs(prefs)
            model.setAlerts(true)
        }
        compose.awaitLive(model, desk.host.id, sid)
        return desk.paneOf(sid, 0) to desk.tabIds(sid)[0]
    }

    private fun away() = compose.runOnUiThread { model.setForeground(false) }

    @After
    fun stop() {
        if (::model.isInitialized) compose.disconnectAll(model)
        Alerts.enabled.value = false
        desk.close()
    }

    private fun progressOf(windowId: String) =
        manager.activeNotifications.firstOrNull { it.tag == Alerts.progressTag(desk.host.id, windowId) && it.id == Alerts.PROGRESS_ID }?.notification

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    /** Lets [ms] pass with the main looper running, for something that must not happen. */
    private fun pause(ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            compose.waitForIdle()
            Thread.sleep(20)
        }
    }

    /**
     * With progress bars on, a tab's bar while the app is away is a quiet progress notification
     * for the tab that follows the bar and goes with it, and when the person is back.
     */
    @Test
    fun aProgressBarWhileAwayIsANotificationForItsTabWhenAskedFor() {
        val (block, window) = start(AlertPrefs(progress = true))
        away()
        desk.rex.progress(block, 1, 30)
        var n: Notification? = null
        compose.awaitThat { n = progressOf(window); n != null }
        assertEquals(Alerts.CHANNEL_PROGRESS, n!!.channelId)
        assertEquals(30, n!!.extras.getInt(Notification.EXTRA_PROGRESS))
        assertEquals(100, n!!.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(app.getString(R.string.progress_normal, 30), n!!.text())
        assertEquals("desk", n!!.extras.getCharSequence(Notification.EXTRA_SUB_TEXT).toString())
        assertTrue(n!!.extras.getCharSequence(Notification.EXTRA_TITLE).toString().endsWith("· build"))

        desk.rex.progress(block, 3)
        compose.awaitThat { progressOf(window)?.extras?.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE) == true }
        desk.rex.progress(block, 0)
        compose.awaitThat { progressOf(window) == null }

        // Back on screen, the bar is the screen's: no notification for it.
        desk.rex.progress(block, 1, 50)
        compose.awaitThat { progressOf(window) != null }
        compose.runOnUiThread { model.setForeground(true) }
        compose.awaitThat { progressOf(window) == null }
    }

    /** Off, the default: the bar stays on screen and makes no notification. */
    @Test
    fun progressBarsMakeNoNotificationByDefault() {
        val (block, window) = start(AlertPrefs())
        away()
        desk.rex.progress(block, 1, 30)
        compose.awaitThat { model.hostStates.value[desk.host.id]?.progress?.get(block) != null }
        pause(1_500)
        assertEquals(null, progressOf(window))
    }
}
