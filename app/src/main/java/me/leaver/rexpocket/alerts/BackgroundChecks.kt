package me.leaver.rexpocket.alerts

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * What Android lets background mode do besides the battery exemption ([Alerts.batteryUnrestricted]),
 * as Settings › Background and notifications shows it, and where each is fixed.
 */
data class BackgroundChecks(
    /** Notifications are on for the app (and, on Android 13+, allowed). */
    val notifications: Boolean,
    /** "Restricted" battery use: Android stops the app's background work altogether. */
    val restricted: Boolean,
    /** Data Saver keeps the app off mobile data in the background. */
    val dataSaver: Boolean,
    /**
     * The background-mode notification can show: notifications allowed and its channel not switched
     * off. When it cannot, background mode still runs, with its notification and buttons hidden.
     */
    val watch: Boolean = notifications,
) {
    companion object {
        fun read(context: Context): BackgroundChecks {
            val activity = context.getSystemService(ActivityManager::class.java)
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            return BackgroundChecks(
                notifications = Alerts.allowed(context),
                restricted = activity?.isBackgroundRestricted == true,
                dataSaver = connectivity?.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED,
                watch = !Alerts.watchHidden(context),
            )
        }

        /** The app's page in Android's settings, where its battery use is set to Unrestricted. */
        fun appDetails(context: Context): Intent =
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

        /** Data Saver's page for the app: unrestricted data. */
        fun openDataSaver(context: Context): Boolean = open(
            context,
            Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS, Uri.parse("package:${context.packageName}")),
            appDetails(context),
        )

        /** Opens the first of [pages] this phone has; some makers leave a settings page out. */
        fun open(context: Context, vararg pages: Intent): Boolean = pages.any { page ->
            runCatching { context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }

        /** dontkillmyapp.com's page for this phone's maker, which lists what each one does besides Android. */
        fun oemTips(): Intent {
            val maker = Build.MANUFACTURER.lowercase().replace(' ', '-')
            val page = if (maker in KNOWN_MAKERS) maker else ""
            return Intent(Intent.ACTION_VIEW, Uri.parse("https://dontkillmyapp.com/$page"))
        }

        /** The makers dontkillmyapp.com has a page for, by the name Android reports. */
        private val KNOWN_MAKERS = setOf(
            "samsung", "xiaomi", "huawei", "honor", "oneplus", "oppo", "vivo", "realme", "meizu", "asus",
            "sony", "nokia", "motorola", "lenovo", "google", "wiko", "htc", "blackview", "tecno", "unihertz",
        )
    }
}
