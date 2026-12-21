package me.leaver.rexpocket

import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.WindowManager
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.core.content.IntentCompat
import me.leaver.rexpocket.alerts.AlertLink
import me.leaver.rexpocket.alerts.Alerts
import me.leaver.rexpocket.alerts.HomeWidget
import me.leaver.rexpocket.alerts.TileStore
import me.leaver.rexpocket.core.ConnectableKind
import me.leaver.rexpocket.alerts.WatchService
import me.leaver.rexpocket.core.HostLink
import me.leaver.rexpocket.diagnostics.Diagnostics
import me.leaver.rexpocket.ui.AuthResult
import me.leaver.rexpocket.ui.LockGate
import me.leaver.rexpocket.ui.Connections
import me.leaver.rexpocket.ui.RexPocketApp
import me.leaver.rexpocket.ui.RexViewModel
import me.leaver.rexpocket.ui.rememberDeviceAuthenticator
import me.leaver.rexpocket.ui.hostListToOpen
import me.leaver.rexpocket.ui.TerminalShortcuts
import me.leaver.rexpocket.ui.terminalShortcutGroup
import me.leaver.rexpocket.ui.readShare

class MainActivity : ComponentActivity() {
    private val model: RexViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // singleTask covers normal launches; the process gate also guards exceptional intent
        // flags/task recreation. Do not even instantiate a second RexViewModel.
        if (!activityOwners.claim(this)) {
            if (savedInstanceState == null) activityOwners.current?.accept(intent)
            finish()
            return
        }
        enableEdgeToEdge()
        // The journal that holds the last few hours, a recording the last process left running (a
        // bug that kills the app is the one worth recording), and the crash handler that writes a
        // failure into it before the app goes.
        Diagnostics.install(this)
        // libghostty, which the first pane's picture needs, loads beside the start rather than in front of it.
        me.leaver.rexpocket.terminal.preloadGhostty()
        // A tapped alert opens its pane, a host link opens Add host, a host list opens the import and
        // something shared from another app waits on its sheet for a tap (it is never sent on its
        // own); a recreated activity has already acted on its intent.
        if (savedInstanceState == null) accept(intent)
        // The hosts start connecting now, not after the first frame or the app lock's prompt: the
        // app itself is left out of the composition while locked. Once per view model. A saved
        // instance means Android closed the app, not the person: its terminal comes back either way.
        model.restore(recreated = savedInstanceState != null)
        // Block screenshots is FLAG_SECURE on the window: screenshots, screen recordings and the
        // picture in recent apps show nothing of the app. With the app lock on, recent apps get no
        // picture either (Android 13 and later). Followed as the settings change.
        lifecycleScope.launch {
            model.security.collect { prefs ->
                if (prefs.blockScreenshots) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(prefs.recentsPicture)
            }
        }
        setContent {
            // Outside the lock gate, which leaves the app out of the composition while locked: the
            // hosts keep their foreground state (and so their background behaviour) either way.
            LifecycleStartEffect(model) {
                model.setForeground(true)
                onStopOrDispose { model.setForeground(false) }
            }
            val locked by model.locked.collectAsState()
            LockGate(
                locked = locked,
                authenticate = rememberDeviceAuthenticator(),
                onAsking = model::lockAsking,
                onResult = { result -> if (result == AuthResult.Confirmed) model.unlocked() else model.lockNotConfirmed() },
            ) { RexPocketApp(model) }
        }
    }

    /**
     * A tapped notification opens its pane, or its host's group; an alert link the app cannot check
     * (one from before a reinstall) opens the home and says it expired. A host link opens Add host.
     * The widget's tap opens the home on Activity, where its counts come from. A Quick Settings
     * tile's long press opens its page (see [tilePreferences]); one that needs a sign-in opens the
     * tailnet's sheet, and one that disconnects a tailnet hosts use asks first. Its way to allow
     * notifications opens Settings › Background and notifications.
     */
    private fun accept(intent: Intent) {
        if (activityOwners.current !== this || isFinishing || isDestroyed) return
        when (intent.action) {
            HomeWidget.ACTION_OPEN_ACTIVITY -> return model.openActivity()
            Alerts.ACTION_OPEN_NOTIFICATIONS -> return model.openNotifications()
            TileService.ACTION_QS_TILE_PREFERENCES -> return tilePreferences(intent)
            TileStore.ACTION_OPEN_PAGE -> return model.openTailnetPage()
            TileStore.ACTION_CONFIRM_OFF -> return model.askTailnetOff()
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
        // A launch from Recents carries the intent the task started with: not a new link.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!fromHistory) {
            if (intent.action == Intent.ACTION_VIEW && intent.data?.scheme.equals(HostLink.SCHEME, ignoreCase = true)) {
                model.openHostLink(intent.dataString.orEmpty())
            } else {
                // "Open with" on a settings backup or a host list: the import shows what it would change.
                hostListToOpen(this, intent)?.let { uri -> model.settingsBackup.readUri(uri) { model.hostImport.readUri(uri) } }
                // Something shared from another app: a settings backup opens its import; anything else waits in the share sheet for a tap.
                readShare(this, intent)?.let { share ->
                    if (!model.settingsBackup.offerShare(share, intent.type) { model.offerShare(share) }) model.offerShare(share)
                }
            }
        }
    }

    /**
     * A long press on one of the app's tiles: a tile with nothing on it opens its picker, the
     * tailnet's tile that tailnet's sheet, and any other (a host's, background mode's) the page that
     * lists the tiles.
     */
    private fun tilePreferences(intent: Intent) {
        val component = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_COMPONENT_NAME, ComponentName::class.java)
        val slot = TileStore.slotOf(component)
        val item = slot?.let { TileStore(this).of(it) }
        when {
            slot != null && item == null -> startActivity(TileStore.pickerIntent(this, slot))
            item?.kind == ConnectableKind.Tailnet -> model.openTailnetPage()
            else -> model.openNotifications()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        activityOwners.current?.accept(intent)
    }

    /** Android's keyboard shortcuts helper (Meta+/) lists the terminal screen's keys while it is up. */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        if (TerminalShortcuts.shown > 0) data += terminalShortcutGroup(this)
    }

    // What `rex open` sends is opened only while this screen is in front and the app lock is open.
    override fun onResume() {
        super.onResume()
        if (activityOwners.current === this) Connections.of(application).clientOpener.resumed(this) { !model.locked.value }
    }

    override fun onPause() {
        Connections.of(application).clientOpener.paused(this)
        super.onPause()
    }

    // Leaving the app is the usual trigger for a tunnel that has to find its way back, so the
    // moment it happens belongs in the diagnostics next to the node's own log.
    override fun onStart() {
        super.onStart()
        if (activityOwners.current === this) {
            Diagnostics.event(LIFECYCLE_TAG, "foreground")
            // Back after long enough away, with the app lock on: locked until the phone says who it is.
            model.lockBack()
        }
    }

    override fun onStop() {
        if (activityOwners.current === this) {
            Diagnostics.event(LIFECYCLE_TAG, "background")
            model.lockAway()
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
