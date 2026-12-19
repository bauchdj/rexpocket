package me.leaver.rexpocket.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import me.leaver.rexpocket.core.AlertPrefs
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Which kinds of alert are on is kept under names an installed app reads back after an update: these
 * pin them, and the defaults a person who never chose gets.
 */
class AlertPrefsStoreTest {
    @Test
    fun theChoicesAreStoredUnderTheirNames() {
        val prefs = MemoryPreferences()
        storeOver(prefs).setAlertPrefs(
            AlertPrefs(waiting = false, failed = false, done = false, messages = false, bells = true, vibrate = false, progress = true),
        )
        assertEquals(
            mapOf(
                "alerts.waiting" to false,
                "alerts.failed" to false,
                "alerts.done" to false,
                "alerts.messages" to false,
                "alerts.bells" to true,
                "alerts.vibrate" to false,
                "alerts.progress" to true,
            ),
            prefs.values,
        )
    }

    @Test
    fun choicesStoredByAnInstalledAppReadBack() {
        val prefs = MemoryPreferences("alerts.done" to false, "alerts.bells" to true, "alerts.progress" to true)
        assertEquals(AlertPrefs(done = false, bells = true, progress = true), storeOver(prefs).alertPrefs())
    }

    @Test
    fun aPersonWhoNeverChoseGetsTheDefaults() {
        assertEquals(AlertPrefs(), storeOver(MemoryPreferences()).alertPrefs())
    }

    @Test
    fun theBackgroundSwitchesAreNotTheirs() {
        val prefs = MemoryPreferences("background_alerts" to true, "background_alerts_on_finished" to true)
        assertEquals(AlertPrefs(), storeOver(prefs).alertPrefs())
        storeOver(prefs).setAlertPrefs(AlertPrefs(done = false))
        assertEquals(true, prefs.values["background_alerts"])
        assertEquals(true, prefs.values["background_alerts_on_finished"])
    }

    private fun storeOver(prefs: MemoryPreferences) = HostStore(object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs
    })

    /** The settings file in memory. */
    private class MemoryPreferences(vararg initial: Pair<String, Any>) : SharedPreferences {
        val values = mutableMapOf(*initial)

        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String, defValue: String?) = values[key] as String? ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
        override fun getInt(key: String, defValue: Int) = values[key] as Int? ?: defValue
        override fun getLong(key: String, defValue: Long) = values[key] as Long? ?: defValue
        override fun getFloat(key: String, defValue: Float) = values[key] as Float? ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = values[key] as Boolean? ?: defValue
        override fun contains(key: String) = key in values
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply { if (value == null) values.remove(key) else values[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = this
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply { values[key] = value }
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply { values[key] = value }
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply { values[key] = value }
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply { values[key] = value }
            override fun remove(key: String): SharedPreferences.Editor = apply { values.remove(key) }
            override fun clear(): SharedPreferences.Editor = apply { values.clear() }
            override fun commit(): Boolean = true
            override fun apply() = Unit
        }
    }
}
