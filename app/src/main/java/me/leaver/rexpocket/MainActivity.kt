package me.leaver.rexpocket

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import me.leaver.rexpocket.alerts.AlertLink
import me.leaver.rexpocket.alerts.Alerts
import me.leaver.rexpocket.alerts.HomeWidget
import me.leaver.rexpocket.alerts.TileStore
import me.leaver.rexpocket.alerts.WatchService
import me.leaver.rexpocket.diagnostics.Diagnostics
import me.leaver.rexpocket.ui.Connections
import me.leaver.rexpocket.ui.RexPocketApp
import me.leaver.rexpocket.ui.RexViewModel

class MainActivity : ComponentActivity() {
    private val model: RexViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // singleTask covers normal launches; the process gate also guards exceptional intent
        // flags/task recreation. Do not even instantiate a second RexViewModel.
        if (!activityOwners.claim(this)) {
            if (savedInstanceState == null) activityOwners.current?.acceptAlert(intent)
            finish()
            return
        }
        enableEdgeToEdge()
        // The journal that holds the last few hours, a recording the last process left running (a
        // bug that kills the app is the one worth recording), and the crash handler that writes a
        // failure into it before the app goes.
        Diagnostics.install(this)
        // A tapped alert opens its pane; a recreated activity has already acted on its intent.
        if (savedInstanceState == null) acceptAlert(intent)
        setContent { RexPocketApp(model) }
    }

    /**
     * A tapped notification: its pane, or its host's group. An alert link the app cannot check (one
     * from before a reinstall) opens the home and says it expired. The widget's tap opens the home
     * on Activity, where its counts come from; a Quick Settings tile's long press, or its way to
     * allow notifications, opens Settings › Background and notifications.
     */
    private fun acceptAlert(intent: Intent) {
        if (activityOwners.current !== this || isFinishing || isDestroyed) return
        when (intent.action) {
            HomeWidget.ACTION_OPEN_ACTIVITY -> return model.openActivity()
            Alerts.ACTION_OPEN_NOTIFICATIONS -> return model.openNotifications()
            TileService.ACTION_QS_TILE_PREFERENCES -> return tilePreferences(intent)
        }
        when (val link = Alerts.linkOf(this, intent)) {
            is AlertLink.Pane -> model.openAlert(link.target)
            is AlertLink.Host -> model.openHostAlerts(link.hostId)
            AlertLink.Expired -> {
                model.alertExpired()
                Toast.makeText(this, R.string.alerts_expired, Toast.LENGTH_LONG).show()
            }
            null -> Unit
        }
    }

    /** A long press on one of the app's tiles: a tile with no host opens its picker, any other the page that lists the tiles. */
    private fun tilePreferences(intent: Intent) {
        val component = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_COMPONENT_NAME, ComponentName::class.java)
        val slot = TileStore.slotOf(component)
        if (slot != null && TileStore(this).of(slot) == null) startActivity(TileStore.pickerIntent(this, slot))
        else model.openNotifications()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        activityOwners.current?.acceptAlert(intent)
    }

    // Leaving the app is the usual trigger for a tunnel that has to find its way back, so the
    // moment it happens belongs in the diagnostics next to the node's own log.
    override fun onStart() {
        super.onStart()
        if (activityOwners.current === this) Diagnostics.event(LIFECYCLE_TAG, "foreground")
    }

    override fun onStop() {
        if (activityOwners.current === this) {
            Diagnostics.event(LIFECYCLE_TAG, "background")
            // The widget's counts as the app leaves: the background watch keeps them fresh from
            // here, when it runs; without it they say when they were read.
            runCatching { HomeWidget.update(this, Connections.of(application), background = WatchService.running) }
        }
        super.onStop()
    }

    override fun onDestroy() {
        try {
            // A finishing activity's ViewModelStore clears during this call. Its teardown is
            // registered before a new Activity can claim the process gate on Main.
            super.onDestroy()
        } finally {
            activityOwners.release(this)
        }
    }
}

private val activityOwners = ActivityOwnerGate<MainActivity>()

private const val LIFECYCLE_TAG = "RexPocketLife"
