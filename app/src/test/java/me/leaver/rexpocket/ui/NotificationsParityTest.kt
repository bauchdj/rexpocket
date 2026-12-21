package me.leaver.rexpocket.ui

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.alerts.Alerts
import me.leaver.rexpocket.alerts.BackgroundChecks
import me.leaver.rexpocket.data.HostStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * Settings › Background and notifications keeps what the old release's page had: the progress bars
 * while away switch, the Progress channel's row, and the background-mode notification's check with
 * a Fix that opens the page where Android hides it.
 */
@RunWith(AndroidJUnit4::class)
class NotificationsParityTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = compose.activity.getString(id)

    private fun onNotificationsPage(check: (RexViewModel) -> Unit) {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.awaitLive(model, desk.host.id, desk.ids.last())
            compose.openSettings()
            compose.tapRow(string(R.string.notifications_title))
            check(model)
        }
    }

    @Test
    fun progressBarsWhileAwayIsASwitchAgain() = onNotificationsPage { model ->
        assertFalse(model.alertPrefs.value.progress)
        compose.row(string(R.string.notifications_progress)).performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(model.alertPrefs.value.progress)
        assertTrue(HostStore(compose.activity.application).alertPrefs().progress)
    }

    @Test
    fun theProgressChannelRowOpensThatChannel() = onNotificationsPage {
        compose.onNode(hasText(string(R.string.alerts_channel_progress)) and androidx.compose.ui.test.hasClickAction())
            .performScrollTo().performClick()
        val opened = shadowOf(compose.activity.application).nextStartedActivity
        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, opened.action)
        assertEquals(Alerts.CHANNEL_PROGRESS, opened.getStringExtra(Settings.EXTRA_CHANNEL_ID))
    }

    @Test
    fun theBackgroundNotificationCheckIsOnThePage() = onNotificationsPage {
        compose.row(string(R.string.bg_watch_check)).performScrollTo()
        compose.onNode(hasText(string(R.string.bg_watch_check_off), substring = true), useUnmergedTree = true).performScrollTo()
    }

    @Test
    fun withoutThePermissionTheNotificationIsHiddenAndFixOpensTheAppsNotifications() {
        shadowOf(compose.activity.application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(Alerts.watchHidden(compose.activity))
        assertEquals(WatchCheck.Hidden, watchCheck(true, BackgroundChecks.read(compose.activity)))
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, Alerts.watchSettings(compose.activity).action)
    }

    @Test
    fun aSwitchedOffChannelHidesItAndFixOpensThatChannel() {
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Alerts.channels(compose.activity)
        val manager = compose.activity.getSystemService(NotificationManager::class.java)
        val watch = manager.getNotificationChannel(Alerts.CHANNEL_WATCH)
        manager.createNotificationChannel(NotificationChannel(watch.id, watch.name, NotificationManager.IMPORTANCE_NONE))
        try {
            assertTrue(Alerts.watchHidden(compose.activity))
            val opened = Alerts.watchSettings(compose.activity)
            assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, opened.action)
            assertEquals(Alerts.CHANNEL_WATCH, opened.getStringExtra(Settings.EXTRA_CHANNEL_ID))
        } finally {
            manager.deleteNotificationChannel(Alerts.CHANNEL_WATCH)
        }
    }

    @Test
    fun allowedItIsShown() {
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(Alerts.watchHidden(compose.activity))
        assertEquals(WatchCheck.Shown, watchCheck(true, BackgroundChecks.read(compose.activity)))
        assertEquals(WatchCheck.ModeOff, watchCheck(false, BackgroundChecks.read(compose.activity)))
    }
}
