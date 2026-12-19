package me.leaver.rexpocket.alerts

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.content.pm.PackageManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.leaver.rexpocket.MainActivity
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.AlertTokens
import me.leaver.rexpocket.diagnostics.Diagnostics
import me.leaver.rexpocket.ui.Connections

// Background alerts: a quiet notification that keeps the app connected while it is away, and a
// loud one when a program in a pane needs the person.

/** The pane an alert opens. */
data class AlertTarget(val hostId: String, val sessionId: String, val blockId: String)

/** One alert, already in the person's words. */
data class Alert(val target: AlertTarget, val title: String, val text: String, val host: String)

object Alerts {
    /**
     * Whether alerts are on, for the whole process: the watch notification's Stop turns them off
     * from outside any screen, and the screens follow.
     */
    val enabled = MutableStateFlow(false)

    private val tokens = AlertTokens<AlertTarget>()
    // All notification changes and intent consumption run on the main dispatcher.
    private val posted = mutableMapOf<String, AlertTarget>()

    /** Notifications are on for the app, and on Android 13 and later the person has allowed them. */
    fun allowed(context: Context): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** True when Android is not throttling background CPU and network for battery saving. */
    fun batteryUnrestricted(context: Context): Boolean {
        val power = context.getSystemService(PowerManager::class.java) ?: return true
        return power.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Prompts the system to exempt RexPocket from battery optimization so OEM freezers do not
     * sever background alert connections, falling back to system battery/app settings.
     */
    @SuppressLint("BatteryLife")
    fun requestBatteryUnrestricted(context: Context): Boolean {
        val packageUri = Uri.fromParts("package", context.packageName, null)
        val candidates = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(packageUri),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(packageUri),
        )
        return candidates.any { intent ->
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }.isSuccess
        }
    }

    /**
     * Starts the watch, which keeps the connections up while the app is away and shows which.
     * Called while the app is on screen, which is when Android allows it.
     */
    fun watch(context: Context) {
        if (WatchService.running) return
        start(context, Intent(context, WatchService::class.java))
    }

    /**
     * Starts the watch with no screen, to connect the hosts kept in the background: after a reboot
     * or an update ([BootReceiver]), both moments Android lets an app start a foreground service from.
     */
    fun restore(context: Context) {
        start(context, Intent(context, WatchService::class.java).setAction(ACTION_RESTORE))
    }

    private fun start(context: Context, intent: Intent) {
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (e: IllegalStateException) {
            // Android 12 and later refuse a foreground service started from the background outside
            // the moments it allows (ForegroundServiceStartNotAllowedException). Say so, as when the
            // service itself cannot go to the foreground; the next time the app is on screen starts it.
            Diagnostics.event("RexPocketWatch", "watch not started: ${e.javaClass.simpleName}")
            stopped(context)
        }
    }

    fun unwatch(context: Context) {
        context.stopService(Intent(context, WatchService::class.java))
    }

    /** Background mode runs again: the note that said Android had stopped it goes, and so does the record. */
    fun backOn(context: Context) {
        NotificationManagerCompat.from(context).cancel(STOPPED_ID)
        if (prefs(context).contains(KEY_ANDROID_STOP)) prefs(context).edit().remove(KEY_ANDROID_STOP).apply()
    }

    /** When Android last stopped background mode and it could not start again, or null. */
    fun androidStop(context: Context): Long? = prefs(context).getLong(KEY_ANDROID_STOP, 0L).takeIf { it > 0L }

    /** Android stopped background mode: Settings says so with its fix, even with notifications off. */
    fun recordAndroidStop(context: Context, at: Long = System.currentTimeMillis()) {
        prefs(context).edit().putLong(KEY_ANDROID_STOP, at).commit()
    }

    /**
     * Tells the person Android stopped background mode and could not start it again; Settings shows
     * the same as a row with its fix, which stays when notifications are not allowed and this cannot show.
     */
    @SuppressLint("MissingPermission")
    fun stopped(context: Context) {
        recordAndroidStop(context)
        if (!allowed(context)) return
        channels(context)
        val open = PendingIntent.getActivity(
            context, 1, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ATTENTION)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(context.getString(R.string.bg_stopped_title))
            .setContentText(context.getString(R.string.bg_stopped_body))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.bg_stopped_body)))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(STOPPED_ID, notification)
    }

    /**
     * Tells the person, while the app is away, that tailnet [id] ([name]) needs a sign-in
     * ([signIn]) or stopped working: hosts on it cannot be reached until then. Posted once; the
     * tailnet's "Sign-in and failures" choice turns it off, and [settleTailnet] takes it back.
     */
    @SuppressLint("MissingPermission")
    fun tailnetTrouble(context: Context, id: String, name: String, signIn: Boolean) {
        if (!allowed(context)) return
        channels(context)
        val open = PendingIntent.getActivity(
            context, 1, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val body = context.getString(if (signIn) R.string.tailnet_alert_sign_in_body else R.string.tailnet_alert_failed_body)
        val notification = NotificationCompat.Builder(context, CHANNEL_ATTENTION)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(context.getString(if (signIn) R.string.tailnet_alert_sign_in else R.string.tailnet_alert_failed, name))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify("tailnet/$id", TAILNET_ID, notification)
    }

    /** The tailnet is well again, or its notifications are off, or the person is back: its notification goes. */
    fun settleTailnet(context: Context, id: String) {
        NotificationManagerCompat.from(context).cancel("tailnet/$id", TAILNET_ID)
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("rexpocket", Context.MODE_PRIVATE)

    fun raise(context: Context, alert: Alert) {
        // Notifications can be turned off in system settings while alerts are on; then there is no one to tell.
        if (!allowed(context)) return
        channels(context)
        tokens.revokeWhere { it.hostId == alert.target.hostId && it.blockId == alert.target.blockId }
        val token = tokens.issue(alert.target)
        val open = Intent(context, MainActivity::class.java)
            .setData(Uri.Builder().scheme(SCHEME).authority("open").appendPath(token).build())
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(context, token.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(context, CHANNEL_ATTENTION)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(alert.title)
            .setContentText(alert.text)
            .setSubText(alert.host)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.text))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        ) {
            val tag = notificationTag(alert.target.hostId, alert.target.blockId)
            NotificationManagerCompat.from(context).notify(tag, ATTENTION_ID, notification)
            posted[tag] = alert.target
        }
    }

    /** The pane no longer waits, or the person went to it: its alert has said what it had to. */
    fun settle(context: Context, hostId: String, blockId: String) {
        val tag = notificationTag(hostId, blockId)
        tokens.revokeWhere { it.hostId == hostId && it.blockId == blockId }
        posted.remove(tag)
        NotificationManagerCompat.from(context).cancel(tag, ATTENTION_ID)
    }

    fun clearHost(context: Context, hostId: String) {
        posted.values.filter { it.hostId == hostId }.toList().forEach { settle(context, hostId, it.blockId) }
        tokens.revokeWhere { it.hostId == hostId }
    }

    fun clearAll(context: Context) {
        posted.values.toList().forEach { settle(context, it.hostId, it.blockId) }
        tokens.revokeWhere { true }
    }

    private fun notificationTag(hostId: String, blockId: String): String = "$hostId/$blockId"

    /** The pane an alert's intent names, once; null for anything this process did not issue. */
    fun consume(intent: Intent?): AlertTarget? {
        val uri = intent?.data ?: return null
        if (uri.scheme != SCHEME || uri.authority != "open" || uri.pathSegments.size != 1) return null
        return tokens.consume(uri.lastPathSegment)
    }

    internal fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_WATCH, context.getString(R.string.alerts_channel_watch), NotificationManager.IMPORTANCE_MIN)
                .apply {
                    description = context.getString(R.string.alerts_channel_watch_body)
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ATTENTION, context.getString(R.string.alerts_channel_attention), NotificationManager.IMPORTANCE_HIGH)
                .apply {
                    description = context.getString(R.string.alerts_channel_attention_body)
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                },
        )
    }

    internal const val CHANNEL_WATCH = "watch"
    internal const val CHANNEL_ATTENTION = "attention"
    private const val TAILNET_ID = 4
    internal const val ACTION_STOP = "me.leaver.rexpocket.alerts.STOP"
    internal const val ACTION_RESTORE = "me.leaver.rexpocket.alerts.RESTORE"
    internal const val STOPPED_ID = 3
    private const val KEY_ANDROID_STOP = "watch.android_stop"
    private const val ATTENTION_ID = 2
    private const val SCHEME = "rexpocket-alert"
}

/**
 * Holds the app in the foreground while it is away, so its connections - and the tailnet node
 * they run over - stay up and Rex's status events keep arriving. It watches nothing itself: the
 * process's connections do, and this only keeps them alive and says which. It stays when the task
 * is swiped away, and when Android kills the process it starts it again (START_STICKY) and the
 * hosts kept in the background connect from what was stored. It ends with Stop, or with the
 * last connection.
 */
class WatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var follow: Job? = null
    private lateinit var connections: Connections

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        // Started by Android with no activity, the journal is not open yet; a restart belongs in it.
        Diagnostics.install(this)
        connections = Connections.of(application)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        Diagnostics.event(TAG, "watch ${action?.substringAfterLast('.')?.lowercase() ?: if (intent == null) "restarted by Android" else "start"}")
        if (action == Alerts.ACTION_STOP) {
            Alerts.enabled.value = false
            stopSelf()
            return START_NOT_STICKY
        }
        Alerts.channels(this)
        // Android started the process again for this (no intent), or a reboot or an update did.
        val restoring = intent == null || action == Alerts.ACTION_RESTORE
        val connected = if (restoring && Alerts.enabled.value) connections.restoreBackground() else 0
        // Every start asked for with startForegroundService must be answered with startForeground.
        if (!foreground() || (restoring && connected == 0)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (follow == null) follow = scope.launch {
            connections.states.map { connections.watchLabel() }.distinctUntilChanged().collect { repost() }
        }
        return START_STICKY
    }

    /** Swiped away from recents: with background alerts on the watch stays, and so do the connections. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Diagnostics.event(TAG, "task removed, background ${if (Alerts.enabled.value) "stays" else "stops"}")
        if (!Alerts.enabled.value) stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        super.onDestroy()
    }

    private fun foreground(): Boolean = try {
        ServiceCompat.startForeground(this, WATCH_ID, notification(), foregroundType())
        // Running again: whatever said Android had stopped it is over.
        Alerts.backOn(this)
        true
    } catch (e: RuntimeException) {
        // Android 12 and later: a start it does not allow from the background
        // (ForegroundServiceStartNotAllowedException), which a restart can be when the app's battery
        // use is restricted. Say so, rather than going quietly.
        Diagnostics.event(TAG, "watch could not go to the foreground: ${e.javaClass.simpleName}")
        Alerts.stopped(this)
        false
    }

    /** The notification again, now the hosts it names changed. */
    @SuppressLint("MissingPermission")
    private fun repost() {
        if (Alerts.allowed(this)) NotificationManagerCompat.from(this).notify(WATCH_ID, notification())
    }

    private fun notification(): Notification {
        val stop = PendingIntent.getService(
            this, 0, Intent(this, WatchService::class.java).setAction(Alerts.ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val label = connections.watchLabel()
        return NotificationCompat.Builder(this, Alerts.CHANNEL_WATCH)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(getString(R.string.alerts_title))
            .setContentText(if (label.isEmpty()) getString(R.string.alerts_channel_watch) else getString(R.string.alerts_watching, label))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open)
            .addAction(0, getString(R.string.alerts_stop), stop)
            .build()
    }

    // Keeping a remote terminal connection open fits none of the platform's named types; the app is
    // installed from its releases, not a store, so the special-use type says what it is instead.
    private fun foregroundType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0

    companion object {
        /** True while the service is up, so asking for the watch again does not start it twice. */
        @Volatile var running = false
            private set

        private const val WATCH_ID = 1
        private const val TAG = "RexPocketWatch"
    }
}
