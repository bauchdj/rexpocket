package me.leaver.rexpocket.alerts

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.content.pm.PackageManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.leaver.rexpocket.MainActivity
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.AlertKind
import me.leaver.rexpocket.core.AlertSigner
import me.leaver.rexpocket.core.PaneProgress
import me.leaver.rexpocket.core.ProgramRecord
import me.leaver.rexpocket.core.ProgressState
import me.leaver.rexpocket.core.approvalKeys
import me.leaver.rexpocket.core.plainText
import me.leaver.rexpocket.core.promptStamp
import me.leaver.rexpocket.data.BackgroundStore
import me.leaver.rexpocket.diagnostics.Diagnostics
import me.leaver.rexpocket.ui.Connections
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

// Background alerts: a quiet notification that keeps the app connected while it is away, and one
// notification per pane whose program needs the person, finished, or asked to tell them something.

/** The pane an alert opens. */
data class AlertTarget(val hostId: String, val sessionId: String, val blockId: String)

/** A tab's progress bar, for its notification: the pane it is from, the tab, its name and host. */
data class ProgressNote(val target: AlertTarget, val windowId: String, val title: String, val host: String, val progress: PaneProgress)

/**
 * One alert, already in the person's words. [reply] and [interrupt] offer those actions; [answer]
 * is the prompt Approve and Deny answer ([me.leaver.rexpocket.core.promptStamp]), null when the
 * program is not an agent's approval prompt the app can answer; [choices] are the quick replies
 * Reply offers beside the keyboard; [windowId] is the pane's tab, which Mute silences.
 */
data class Alert(
    val target: AlertTarget,
    val title: String,
    val text: String,
    val host: String,
    val kind: AlertKind = AlertKind.Waiting,
    val loud: Boolean = true,
    val reply: Boolean = false,
    val interrupt: Boolean = false,
    val answer: String? = null,
    val choices: List<String> = emptyList(),
    val windowId: String? = null,
)

/** What a notification's action asks of the pane. */
sealed interface AlertAction {
    data class Reply(val text: String) : AlertAction
    data object Interrupt : AlertAction

    /** Approve or Deny the prompt [stamp] names: sent only while the pane's record is still that prompt. */
    data class Answer(val approve: Boolean, val stamp: String) : AlertAction
}

/** How a notification's action went. */
enum class AlertOutcome {
    /** Rex has the input: the alert has done its job. */
    Sent,

    /** Approve or Deny found another prompt in the pane, or none: nothing was typed. */
    Changed,

    /** The pane could not be reached. */
    NotSent,
}

/** What a tapped notification asks the app to open, once its signature is checked. */
sealed interface AlertLink {
    /** An alert's pane. */
    data class Pane(val target: AlertTarget) : AlertLink

    /** A host's group summary: the app at that host. */
    data class Host(val hostId: String) : AlertLink

    /** An alert link whose signature this install cannot check: made before a reinstall, or by someone else. */
    data object Expired : AlertLink
}

/**
 * What a program said about a pane, as the notification's text: [word] (the state in the app's
 * words) and, when the program gave one, its message made plain.
 */
internal fun alertText(word: String, msg: String?): String = plainText(msg)?.let { "$word: $it" } ?: word

/** A program's desktop notification as one line: its title, when it has one the body does not repeat, then the body. */
internal fun noteText(title: String, body: String): String? {
    val t = plainText(title, max = 80)
    val b = plainText(body) ?: t ?: return null
    return if (t != null && t != b) "$t: $b" else b
}

/**
 * Whether a notification for a pane of [kind] offers Reply. A failed program is not asked a
 * question, and a credential is typed into the app, never into a notification that shows what was
 * sent: [record] is what the pane reports.
 */
internal fun replyOffered(kind: AlertKind, record: ProgramRecord?): Boolean =
    kind != AlertKind.Failed && !(record?.state == "blocked" && record.kind == "auth")

/**
 * The prompt Approve and Deny of a notification of [kind] answer ([promptStamp]), or null when it
 * offers none: only an approval prompt of an agent whose keys the phone knows ([approvalKeys]),
 * and only when the notification is about that prompt, not a message [message] the pane sent.
 */
internal fun answerStamp(kind: AlertKind, message: String?, record: ProgramRecord?): String? =
    record?.takeIf { kind == AlertKind.Waiting && message == null && approvalKeys(it) != null }?.let(::promptStamp)

object Alerts {
    /**
     * Whether alerts are on, for the whole process: the watch notification's Stop turns them off
     * from outside any screen, and the screens follow.
     */
    val enabled = MutableStateFlow(false)

    /**
     * What carries out a notification's Reply, Interrupt, Approve or Deny: the connections set it,
     * and answer [AlertOutcome.Sent] once Rex has the input. Null while there is none.
     */
    @Volatile var actions: (suspend (AlertTarget, AlertAction) -> AlertOutcome)? = null

    /**
     * What mutes a tab from a notification's Mute: the connections set it, and keep the tab's choice.
     * Null while there is none, and then a notification offers no Mute.
     */
    @Volatile var mute: ((hostId: String, windowId: String) -> Unit)? = null

    /**
     * What is up, by pane and oldest first, so a failed reply can be shown again and a group knows
     * when it is empty. A notification's action runs off the main thread, so reading it all is [postedOf].
     */
    private val posted = Collections.synchronizedMap(LinkedHashMap<String, Alert>())

    private fun postedOf(hostId: String): List<Alert> = synchronized(posted) { posted.values.filter { it.target.hostId == hostId } }

    /** Panes whose notification now says how an action went, and goes by itself (setTimeoutAfter). */
    private val confirming = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var signer: AlertSigner? = null

    /**
     * The install's key for alert links: made once, kept in app-private storage that no backup and
     * no export holds (noBackupFilesDir), never logged.
     */
    @Synchronized
    private fun signer(context: Context): AlertSigner {
        val file = File(context.applicationContext.noBackupFilesDir, KEY_FILE)
        // The key in memory while its file is there: one that was cleared under the process is made again.
        signer?.takeIf { file.exists() }?.let { return it }
        val key = runCatching { file.readBytes() }.getOrNull()?.takeIf { it.size >= AlertSigner.MIN_KEY_BYTES }
            ?: AlertSigner.newKey().also { k ->
                val tmp = File(file.parentFile, "$KEY_FILE.tmp")
                tmp.writeBytes(k)
                tmp.renameTo(file)
            }
        return AlertSigner(key).also { signer = it }
    }

    /** Notifications are on for the app, and on Android 13 and later the person has allowed them. */
    fun allowed(context: Context): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Whether the person turned [kind]'s channel off in Android's settings. */
    fun channelBlocked(context: Context, kind: AlertKind): Boolean = channelOff(context, channelOf(kind))

    /** Whether the person turned channel [id] off in Android's settings. */
    fun channelOff(context: Context, id: String): Boolean {
        channels(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.getNotificationChannel(id)?.importance == NotificationManager.IMPORTANCE_NONE
    }

    /**
     * True when Android hides the background-mode notification: notifications not allowed, or its
     * channel switched off. The service runs either way; only its notification and buttons are gone.
     */
    fun watchHidden(context: Context): Boolean = !allowed(context) || channelOff(context, CHANNEL_WATCH)

    /** Where to show the background-mode notification again: the app's notifications, or its channel. */
    fun watchSettings(context: Context): Intent = channelSettings(context, if (allowed(context)) CHANNEL_WATCH else null)

    /** Android's page for the app's notifications, or for one [kind]'s channel: sound, vibration, lock screen. */
    fun systemSettings(context: Context, kind: AlertKind? = null): Intent = channelSettings(context, kind?.let(::channelOf))

    /** Android's page for the app's notifications, or for channel [id]. */
    fun channelSettings(context: Context, id: String?): Intent {
        channels(context)
        val intent = if (id == null) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        } else {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, id)
        }
        return intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Opens Settings › Background and notifications in the app: [MainActivity]'s action. */
    fun notificationsPage(context: Context): Intent =
        Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_NOTIFICATIONS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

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

    /**
     * Posts [alert]. With [note] it is the alert again saying why an action did not go through,
     * quiet unless [sound]: a failed send alerts once, as the person is waiting for it.
     */
    @SuppressLint("MissingPermission")
    fun raise(context: Context, alert: Alert, note: String? = null, sound: Boolean = false) {
        // Notifications can be turned off in system settings while alerts are on; then there is no one to tell.
        if (!allowed(context)) return
        channels(context)
        val target = alert.target
        val tap = PendingIntent.getActivity(context, tagOf(target).hashCode(), openIntent(context, target), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = note ?: alert.text
        val builder = NotificationCompat.Builder(context, channelOf(alert.kind))
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(alert.title)
            .setContentText(text)
            .setSubText(alert.host)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(
                when (alert.kind) {
                    AlertKind.Failed -> NotificationCompat.CATEGORY_ERROR
                    AlertKind.Done -> NotificationCompat.CATEGORY_STATUS
                    else -> NotificationCompat.CATEGORY_MESSAGE
                },
            )
            .setPriority(if (alert.kind == AlertKind.Waiting || alert.kind == AlertKind.Failed) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setSilent(if (note != null) !sound else !alert.loud)
            .setGroup(groupOf(target))
            // Only the pane's own notification sounds; its group's summary stays quiet.
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
        var offered = 0
        // Approve and Deny answer an agent's approval prompt with its own keys. They want the phone
        // unlocked (Android 12 and later ask on a lock screen): an approval runs something on the
        // computer. A notification shows three actions, so they take Interrupt's place; Deny stops
        // the agent's action as Interrupt would.
        val answer = alert.answer
        if (answer != null) {
            builder.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_check, context.getString(R.string.alerts_approve), actionIntent(context, alert, ACTION_APPROVE, mutable = false, stamp = answer))
                    .setShowsUserInterface(false)
                    .setAuthenticationRequired(true)
                    .build(),
            )
            builder.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_block, context.getString(R.string.alerts_deny), actionIntent(context, alert, ACTION_DENY, mutable = false, stamp = answer))
                    .setShowsUserInterface(false)
                    .setAuthenticationRequired(true)
                    .build(),
            )
            offered += 2
        }
        if (alert.reply) {
            val input = RemoteInput.Builder(KEY_REPLY).setLabel(context.getString(R.string.alerts_reply_hint))
                .apply { if (alert.choices.isNotEmpty()) setChoices(alert.choices.toTypedArray<CharSequence>()) }
                .build()
            builder.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_return, context.getString(R.string.alerts_reply), actionIntent(context, alert, ACTION_REPLY, mutable = true))
                    .addRemoteInput(input)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                    .setShowsUserInterface(false)
                    .setAllowGeneratedReplies(false)
                    .build(),
            )
            offered++
        }
        if (alert.interrupt && answer == null) {
            builder.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_stop, context.getString(R.string.alerts_interrupt), actionIntent(context, alert, ACTION_INTERRUPT, mutable = false))
                    .setShowsUserInterface(false)
                    .build(),
            )
            offered++
        }
        // Mute in the slot left, if one is and something can mute the tab: a notification shows three actions.
        if (alert.windowId != null && mute != null && offered < MAX_ACTIONS) {
            builder.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_notifications_off, context.getString(R.string.alerts_mute), actionIntent(context, alert, ACTION_MUTE, mutable = false))
                    .setShowsUserInterface(false)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MUTE)
                    .build(),
            )
        }
        synchronized(posted) {
            posted.remove(tagOf(target))
            posted[tagOf(target)] = alert
        }
        confirming.remove(tagOf(target))
        NotificationManagerCompat.from(context).notify(tagOf(target), PANE_ID, builder.build())
        summarize(context, target.hostId, alert)
    }

    /** The pane no longer waits, or the person went to it: its alert has said what it had to. */
    fun settle(context: Context, hostId: String, blockId: String) {
        val tag = tagOf(hostId, blockId)
        val manager = NotificationManagerCompat.from(context)
        // A note saying how an action went goes by itself, in a few seconds; the pane going back
        // to work, as it does once it has the answer, leaves it.
        if (!confirming.contains(tag) || posted.containsKey(tag)) manager.cancel(tag, PANE_ID)
        val gone = posted.remove(tag) ?: return
        val left = postedOf(hostId)
        if (left.isEmpty()) manager.cancel(groupOf(gone.target), SUMMARY_ID) else summarize(context, hostId, left.last())
    }

    /** Every notification of host [hostId]: it is no longer connected, or no longer saved. */
    fun clearHost(context: Context, hostId: String) {
        val manager = NotificationManagerCompat.from(context)
        val prefix = "$hostId/"
        // What Android shows, not only what this process posted: a restart forgets the latter.
        runCatching { manager.activeNotifications }.getOrDefault(emptyList())
            .filter { it.tag?.startsWith(prefix) == true || it.tag == "host/$hostId" || it.tag?.startsWith("progress/$prefix") == true }
            .forEach { manager.cancel(it.tag, it.id) }
        synchronized(posted) { posted.keys.removeAll { it.startsWith(prefix) } }
        confirming.removeAll { it.startsWith(prefix) }
    }

    fun clearAll(context: Context) {
        synchronized(posted) { posted.values.toList() }.forEach { settle(context, it.target.hostId, it.target.blockId) }
    }

    /**
     * A tab's progress bar as a notification of its own, on the quiet progress channel: the tab's
     * name, the host, and the bar (Android's own, indeterminate for work with no percent). Changing
     * it says nothing new aloud; a tap opens the pane the bar is from.
     */
    @SuppressLint("MissingPermission")
    fun progress(context: Context, note: ProgressNote) {
        if (!allowed(context)) return
        channels(context)
        val target = note.target
        val tag = progressTag(target.hostId, note.windowId)
        val tap = PendingIntent.getActivity(context, tag.hashCode(), openIntent(context, target), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val p = note.progress
        val percent = p.percent
        val busy = p.state == ProgressState.Indeterminate || percent == null
        val text = when (p.state) {
            ProgressState.Normal -> context.getString(R.string.progress_normal, percent ?: 0)
            ProgressState.Indeterminate -> context.getString(R.string.progress_busy)
            ProgressState.Error -> if (percent != null) context.getString(R.string.progress_error, percent) else context.getString(R.string.progress_error_plain)
            ProgressState.Paused -> if (percent != null) context.getString(R.string.progress_paused, percent) else context.getString(R.string.progress_paused_plain)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(note.title)
            .setContentText(text)
            .setSubText(note.host)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, if (busy) 0 else percent, busy && p.state == ProgressState.Indeterminate)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(tag, PROGRESS_ID, notification)
    }

    /** The tab's bar went, or the person is back: its progress notification goes. */
    fun clearProgress(context: Context, hostId: String, windowId: String) {
        NotificationManagerCompat.from(context).cancel(progressTag(hostId, windowId), PROGRESS_ID)
    }

    /** A tab's progress notification tag: its host and its id. */
    fun progressTag(hostId: String, windowId: String) = "progress/$hostId/$windowId"

    /**
     * Puts the pane's alert back up, saying [why] an action on it did not go through, with a sound
     * this once. After a restart the app has no record of it: [fallback], made from the action's
     * own intent, stands in, so the reply's spinner always stops.
     */
    fun failed(context: Context, target: AlertTarget, why: String, fallback: Alert? = null) {
        val alert = posted[tagOf(target)] ?: fallback ?: return
        raise(context, alert, note = why, sound = true)
    }

    /**
     * Approve or Deny found the pane asking something else, or nothing: the alert comes back,
     * quietly, saying so, without Approve and Deny, and its tap opens the pane to see what it asks.
     */
    fun changed(context: Context, target: AlertTarget, fallback: Alert? = null) {
        val alert = posted[tagOf(target)] ?: fallback ?: return
        raise(context, alert.copy(answer = null), note = context.getString(R.string.alerts_prompt_changed))
    }

    /**
     * An action went through: the pane's notification says so ([what]: "Sent: yes"), quietly, with
     * nothing to tap but the pane, and goes by itself after [CONFIRM_MS]. Replacing the notification
     * is also what stops the reply's spinner.
     */
    @SuppressLint("MissingPermission")
    fun confirm(context: Context, target: AlertTarget, what: String, fallback: Alert? = null) {
        val tag = tagOf(target)
        val alert = posted[tag] ?: fallback
        settle(context, target.hostId, target.blockId)
        if (alert == null || !allowed(context)) return
        val tap = PendingIntent.getActivity(context, tag.hashCode(), openIntent(context, target), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note = NotificationCompat.Builder(context, channelOf(alert.kind))
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(alert.title)
            .setContentText(what)
            .setSubText(alert.host)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(CONFIRM_MS)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        confirming += tag
        NotificationManagerCompat.from(context).notify(tag, PANE_ID, note)
    }

    /**
     * One summary per host, so the system shows a host's panes as one group, whatever session they
     * are in: with many hosts each is one line in the shade, which opens to its panes. It lists
     * them, goes with the last of them, and its tap opens the app at that host.
     */
    @SuppressLint("MissingPermission")
    private fun summarize(context: Context, hostId: String, alert: Alert) {
        val group = groupOf(alert.target)
        val alerts = postedOf(hostId)
        val count = context.resources.getQuantityString(R.plurals.alerts_summary, alerts.size, alerts.size)
        val inbox = NotificationCompat.InboxStyle().setSummaryText(alert.host)
        alerts.takeLast(SUMMARY_LINES).forEach { inbox.addLine("${it.title}: ${it.text}") }
        val tap = PendingIntent.getActivity(context, group.hashCode(), hostIntent(context, hostId), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val summary = NotificationCompat.Builder(context, channelOf(alert.kind))
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(alert.host)
            .setContentText(count)
            .setSubText(alert.host)
            .setStyle(inbox)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setGroup(group)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setSilent(true)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(group, SUMMARY_ID, summary)
    }

    /** A host's group: every pane of that host that has something to say, in any session. */
    internal fun groupOf(target: AlertTarget) = "host/${target.hostId}"

    /**
     * A pane's notification tag: its host and its id, since two hosts - the same Rex saved twice,
     * say - can have panes with the same id.
     */
    fun tagOf(hostId: String, blockId: String) = "$hostId/$blockId"

    private fun tagOf(target: AlertTarget) = tagOf(target.hostId, target.blockId)

    /**
     * What a tap on a pane's notification opens: the pane, named in the intent with the install's
     * signature over it. The activity an alert starts is exported, so it opens only what the app
     * itself signed, not a pane named by whoever sent the intent: opening a pane takes it, and that
     * resizes it on the desktop. Unlike a token held in memory, the signature still opens its pane
     * after Android killed and restarted the process, and after any number of later alerts.
     */
    internal fun openIntent(context: Context, target: AlertTarget): Intent {
        val sig = signer(context).sign(LINK_PANE, target.hostId, target.sessionId, target.blockId)
        val uri = Uri.Builder().scheme(SCHEME).authority(LINK_PANE)
            .appendQueryParameter(Q_HOST, target.hostId).appendQueryParameter(Q_SESSION, target.sessionId)
            .appendQueryParameter(Q_BLOCK, target.blockId).appendQueryParameter(Q_SIG, sig).build()
        return Intent(context, MainActivity::class.java).setData(uri)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    /** What a tap on a host's group summary opens: the app at that host, signed as [openIntent] is. */
    internal fun hostIntent(context: Context, hostId: String): Intent {
        val sig = signer(context).sign(LINK_HOST, hostId)
        val uri = Uri.Builder().scheme(SCHEME).authority(LINK_HOST)
            .appendQueryParameter(Q_HOST, hostId).appendQueryParameter(Q_SIG, sig).build()
        return Intent(context, MainActivity::class.java).setData(uri)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    /**
     * What an alert's intent asks to open, once its signature is checked; [AlertLink.Expired] for
     * an alert link this install did not sign (one from before a reinstall, or anyone else's), and
     * null for an intent that is no alert's.
     */
    fun linkOf(context: Context, intent: Intent?): AlertLink? {
        val uri = intent?.data ?: return null
        if (uri.scheme != SCHEME) return null
        val sig = uri.getQueryParameter(Q_SIG)
        val host = uri.getQueryParameter(Q_HOST)
        return when (uri.authority) {
            LINK_PANE -> {
                val session = uri.getQueryParameter(Q_SESSION)
                val block = uri.getQueryParameter(Q_BLOCK)
                if (host == null || session == null || block == null || !signer(context).verify(sig, LINK_PANE, host, session, block)) {
                    AlertLink.Expired
                } else {
                    AlertLink.Pane(AlertTarget(host, session, block))
                }
            }
            LINK_HOST -> if (host == null || !signer(context).verify(sig, LINK_HOST, host)) AlertLink.Expired else AlertLink.Host(host)
            else -> AlertLink.Expired
        }
    }

    private fun actionIntent(context: Context, alert: Alert, action: String, mutable: Boolean, stamp: String? = null): PendingIntent {
        val target = alert.target
        // Explicit, to a receiver nothing outside the app can reach; a reply's text is filled in by
        // the system. The alert's words go with it, so a process started again can still say how it went.
        val intent = Intent(context, AlertActionReceiver::class.java)
            .setAction(action)
            .putExtra(EXTRA_HOST_ID, target.hostId)
            .putExtra(EXTRA_SESSION, target.sessionId)
            .putExtra(EXTRA_BLOCK, target.blockId)
            .putExtra(EXTRA_TITLE, alert.title)
            .putExtra(EXTRA_HOST, alert.host)
            .putExtra(EXTRA_KIND, alert.kind.name)
            .apply { alert.windowId?.let { putExtra(EXTRA_WINDOW, it) } }
            .apply { stamp?.let { putExtra(EXTRA_STAMP, it) } }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, (tagOf(target) + action).hashCode(), intent, flags)
    }

    /** The alert an action's [intent] came from, from its own words: for a process that has no record of it. */
    internal fun alertOf(intent: Intent, target: AlertTarget): Alert = Alert(
        target = target,
        title = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
        text = "",
        host = intent.getStringExtra(EXTRA_HOST).orEmpty(),
        kind = AlertKind.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KIND) } ?: AlertKind.Waiting,
        windowId = intent.getStringExtra(EXTRA_WINDOW),
    )

    /**
     * Tab [windowId] of [hostId] muted from a notification: through the connections when there are
     * some, else straight into the stored choices, which the next start reads.
     */
    internal fun muteTab(context: Context, hostId: String, windowId: String) {
        val handler = mute
        if (handler != null) {
            handler(hostId, windowId)
        } else {
            val store = BackgroundStore(context)
            val all = store.hosts()
            store.setHosts(all.with(hostId, all.of(hostId).withMuted(windowId, true)))
        }
    }

    internal fun channelOf(kind: AlertKind) = when (kind) {
        AlertKind.Waiting -> CHANNEL_ATTENTION
        AlertKind.Failed -> CHANNEL_FAILED
        AlertKind.Done -> CHANNEL_DONE
        AlertKind.Message -> CHANNEL_MESSAGES
    }

    internal fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        fun channel(id: String, name: Int, body: Int, importance: Int) = manager.createNotificationChannel(
            NotificationChannel(id, context.getString(name), importance).apply {
                description = context.getString(body)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            },
        )
        channel(CHANNEL_WATCH, R.string.alerts_channel_watch, R.string.alerts_channel_watch_body, NotificationManager.IMPORTANCE_MIN)
        channel(CHANNEL_ATTENTION, R.string.alerts_channel_attention, R.string.alerts_channel_attention_body, NotificationManager.IMPORTANCE_HIGH)
        failedChannel(context, manager)
        channel(CHANNEL_DONE, R.string.alerts_channel_done, R.string.alerts_channel_done_body, NotificationManager.IMPORTANCE_DEFAULT)
        channel(CHANNEL_MESSAGES, R.string.alerts_channel_messages, R.string.alerts_channel_messages_body, NotificationManager.IMPORTANCE_DEFAULT)
        channel(CHANNEL_PROGRESS, R.string.alerts_channel_progress, R.string.alerts_channel_progress_body, NotificationManager.IMPORTANCE_LOW)
    }

    /**
     * Failures have their own channel since failures and waits were split. Made once, from what
     * the person set on Needs you, which failures went on before: its importance (off stays off),
     * sound, vibration, lights, badge and lock screen. Do Not Disturb's override is Android's to
     * give, so it starts unset, as on any new channel.
     */
    private fun failedChannel(context: Context, manager: NotificationManager) {
        val existing = manager.getNotificationChannel(CHANNEL_FAILED)
        if (existing != null) {
            // Only the name and description follow the app's language; the rest is the person's.
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_FAILED, context.getString(R.string.alerts_channel_failed), existing.importance)
                    .apply { description = context.getString(R.string.alerts_channel_failed_body) },
            )
            return
        }
        val from = manager.getNotificationChannel(CHANNEL_ATTENTION)
        val channel = NotificationChannel(CHANNEL_FAILED, context.getString(R.string.alerts_channel_failed), from?.importance ?: NotificationManager.IMPORTANCE_HIGH)
        channel.description = context.getString(R.string.alerts_channel_failed_body)
        channel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        if (from != null) {
            channel.setSound(from.sound, from.audioAttributes)
            channel.enableVibration(from.shouldVibrate())
            from.vibrationPattern?.let { channel.vibrationPattern = it }
            channel.enableLights(from.shouldShowLights())
            channel.lightColor = from.lightColor
            channel.lockscreenVisibility = from.lockscreenVisibility
            channel.setShowBadge(from.canShowBadge())
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * A bell in the pane on screen: a short buzz, as a notification's vibration, so the system's
     * own switches apply - none in silent mode, and none where notification vibration is off.
     */
    fun buzz(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java)
        if (audio?.ringerMode == AudioManager.RINGER_MODE_SILENT) return
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        } ?: return
        if (!vibrator.hasVibrator()) return
        val effect = VibrationEffect.createOneShot(BUZZ_MS, VibrationEffect.DEFAULT_AMPLITUDE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        }
    }

    internal const val CHANNEL_WATCH = "watch"
    internal const val CHANNEL_ATTENTION = "attention"
    internal const val CHANNEL_FAILED = "failed"
    internal const val CHANNEL_DONE = "done"
    internal const val CHANNEL_MESSAGES = "messages"
    internal const val CHANNEL_PROGRESS = "progress"
    internal const val EXTRA_HOST = "host"
    internal const val EXTRA_HOST_ID = "host_id"
    internal const val EXTRA_SESSION = "session"
    internal const val EXTRA_BLOCK = "block"
    internal const val EXTRA_TITLE = "title"
    internal const val EXTRA_KIND = "kind"
    internal const val EXTRA_WINDOW = "window"
    internal const val EXTRA_STAMP = "stamp"
    internal const val KEY_REPLY = "reply"
    private const val TAILNET_ID = 4
    internal const val ACTION_STOP = "me.leaver.rexpocket.alerts.STOP"
    internal const val ACTION_OPEN_NOTIFICATIONS = "me.leaver.rexpocket.OPEN_NOTIFICATIONS"
    internal const val ACTION_RESTORE = "me.leaver.rexpocket.alerts.RESTORE"
    internal const val ACTION_REPLY = "me.leaver.rexpocket.alerts.REPLY"
    internal const val ACTION_INTERRUPT = "me.leaver.rexpocket.alerts.INTERRUPT"
    internal const val ACTION_APPROVE = "me.leaver.rexpocket.alerts.APPROVE"
    internal const val ACTION_DENY = "me.leaver.rexpocket.alerts.DENY"
    internal const val ACTION_MUTE = "me.leaver.rexpocket.alerts.MUTE"
    internal const val PANE_ID = 2
    internal const val STOPPED_ID = 3
    internal const val PROGRESS_ID = 5

    /** How long a note saying how an action went stays. */
    internal const val CONFIRM_MS = 4_000L
    private const val SUMMARY_ID = 4
    private const val SUMMARY_LINES = 6
    private const val MAX_ACTIONS = 3
    private const val BUZZ_MS = 60L
    private const val SCHEME = "rexpocket-alert"
    private const val LINK_PANE = "open"
    private const val LINK_HOST = "host"
    private const val Q_HOST = "h"
    private const val Q_SESSION = "s"
    private const val Q_BLOCK = "b"
    private const val Q_SIG = "sig"
    private const val KEY_FILE = "alert-link.key"
    private const val KEY_ANDROID_STOP = "watch.android_stop"
}

/**
 * A notification's Reply, Interrupt, Approve, Deny or Mute. The first four hand the input to the
 * connection the app has open and wait for Rex to take it: then the notification says so for a
 * moment, as the person has answered; otherwise the alert comes back saying it was not sent.
 */
class AlertActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val target = AlertTarget(
            intent.getStringExtra(Alerts.EXTRA_HOST_ID) ?: return,
            intent.getStringExtra(Alerts.EXTRA_SESSION) ?: return,
            intent.getStringExtra(Alerts.EXTRA_BLOCK) ?: return,
        )
        val app = context.applicationContext
        val fallback = Alerts.alertOf(intent, target)
        if (intent.action == Alerts.ACTION_MUTE) {
            val window = intent.getStringExtra(Alerts.EXTRA_WINDOW) ?: return
            Alerts.muteTab(app, target.hostId, window)
            Alerts.confirm(app, target, app.getString(R.string.alerts_muted), fallback)
            return
        }
        val action = when (intent.action) {
            Alerts.ACTION_REPLY -> AlertAction.Reply(RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Alerts.KEY_REPLY)?.toString() ?: return)
            Alerts.ACTION_INTERRUPT -> AlertAction.Interrupt
            Alerts.ACTION_APPROVE, Alerts.ACTION_DENY ->
                AlertAction.Answer(intent.action == Alerts.ACTION_APPROVE, intent.getStringExtra(Alerts.EXTRA_STAMP) ?: return)
            else -> return
        }
        val pending = goAsync()
        scope.launch {
            try {
                val handler = Alerts.actions
                val outcome = handler?.let { withTimeoutOrNull(SEND_MS) { runCatching { it(target, action) }.getOrDefault(AlertOutcome.NotSent) } }
                when (outcome) {
                    AlertOutcome.Sent -> Alerts.confirm(app, target, done(app, action), fallback)
                    AlertOutcome.Changed -> Alerts.changed(app, target, fallback)
                    AlertOutcome.NotSent, null -> Alerts.failed(app, target, app.getString(R.string.alerts_not_sent), fallback)
                }
            } finally {
                pending.finish()
            }
        }
    }

    /** What an action that went through says. */
    private fun done(context: Context, action: AlertAction): String = when (action) {
        is AlertAction.Reply -> context.getString(R.string.alerts_sent, plainText(action.text, max = 80) ?: action.text)
        AlertAction.Interrupt -> context.getString(R.string.alerts_interrupted)
        is AlertAction.Answer -> context.getString(if (action.approve) R.string.alerts_approved else R.string.alerts_denied)
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** A broadcast may run for 10 s; the input has that, less a margin to put the alert back. */
        const val SEND_MS = 8_000L
    }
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
    private var widget: Job? = null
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
        // The home screen widget's counts follow the hosts' programs while the watch runs, at most
        // every few seconds: a launcher redraws a widget slowly, and a count is not a call to act.
        if (widget == null) widget = scope.launch {
            combine(connections.states, connections.marks.seen) { _, _ -> }.conflate().collect {
                HomeWidget.update(this@WatchService, connections, background = true)
                delay(WIDGET_MS)
            }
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
        // The widget says from now on that its counts may be stale.
        runCatching { HomeWidget.update(this, connections, background = false) }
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

        /** The least time between two writes of the widget's counts. */
        private const val WIDGET_MS = 3_000L
    }
}
