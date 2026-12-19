package me.leaver.rexpocket.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.TailscaleMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An installed app keeps its tailnet join across an update only while the settings are stored under
 * the names they were stored under. These pin the names of the build that joined a Netbird network,
 * which this one is installed over in place.
 */
class TailnetSettingsStoreTest {
    @Test
    fun theJoinIsStoredUnderTheNamesOfTheBuildThatShippedThem() {
        val prefs = MemoryPreferences()
        val store = storeOver(prefs)
        store.setTailscale(
            TailscaleSettings(
                enabled = true,
                hostname = " pixel ",
                backend = TailnetBackend.Netbird,
                managementUrl = " https://netbird.example.com ",
            ),
        )
        assertEquals("netbird", prefs.values["tailnet_backend"])
        assertEquals(true, prefs.values["tailscale_enabled"])
        assertEquals("pixel", prefs.values["tailscale_hostname"])
        assertEquals("https://netbird.example.com", prefs.values["netbird_management_url"])
    }

    @Test
    fun aJoinStoredByThatBuildReadsBack() {
        val prefs = MemoryPreferences(
            "tailnet_backend" to "netbird",
            "tailscale_enabled" to true,
            "tailscale_hostname" to "pixel",
            "netbird_management_url" to "https://netbird.example.com",
        )
        assertEquals(
            TailscaleSettings(
                mode = TailscaleMode.BuiltIn,
                enabled = true,
                hostname = "pixel",
                backend = TailnetBackend.Netbird,
                managementUrl = "https://netbird.example.com",
            ),
            storeOver(prefs).tailscale(),
        )
    }

    @Test
    fun theFileIsTheOneTheAppHasAlwaysUsed() {
        val prefs = MemoryPreferences()
        storeOver(prefs).tailscale()
        assertEquals(listOf("rexpocket"), prefs.opened)
    }

    @Test
    fun aJoinStoredBeforeBackendsIsTailscale() {
        val prefs = MemoryPreferences("tailscale_enabled" to true, "tailscale_hostname" to "pixel")
        val settings = storeOver(prefs).tailscale()
        assertEquals(TailnetBackend.Tailscale, settings.backend)
        assertEquals("", settings.managementUrl)
        assertTrue(settings.enabled)
    }

    private fun storeOver(prefs: MemoryPreferences) = HostStore(object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            prefs.opened += name
            return prefs
        }
    })

    /** The settings file in memory, with the names it was opened under. */
    private class MemoryPreferences(vararg initial: Pair<String, Any>) : SharedPreferences {
        val values = mutableMapOf(*initial)
        val opened = mutableListOf<String>()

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
            private val pending = mutableMapOf<String, Any?>()

            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply { pending[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = apply { pending[key] = values }
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply { pending[key] = value }
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply { pending[key] = value }
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply { pending[key] = value }
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply { pending[key] = value }
            override fun remove(key: String): SharedPreferences.Editor = apply { pending[key] = null }
            override fun clear(): SharedPreferences.Editor = apply { values.clear() }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                for ((key, value) in pending) if (value == null) values.remove(key) else values[key] = value
                pending.clear()
            }
        }
    }
}
