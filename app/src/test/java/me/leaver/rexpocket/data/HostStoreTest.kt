package me.leaver.rexpocket.data

import android.content.SharedPreferences
import me.leaver.rexpocket.core.BarKey
import me.leaver.rexpocket.core.HostAddressParser
import me.leaver.rexpocket.core.KeyArrangement
import me.leaver.rexpocket.core.KeyBarMode
import me.leaver.rexpocket.core.Pill
import me.leaver.rexpocket.core.PaneEdge
import me.leaver.rexpocket.core.Rotation
import me.leaver.rexpocket.core.ScreenPrefs
import me.leaver.rexpocket.core.TerminalColors
import me.leaver.rexpocket.core.TopBarHide
import me.leaver.rexpocket.ui.asSavedHost
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * The host list and its SSH secrets as the store keeps them: a keystore that fails for a moment
 * loses no saved secret and says it could not open one, and listing and saving hosts open none (a
 * connection does, when it asks). The keystore here is a plain AES key.
 */
class HostStoreTest {
    private val prefs = MemoryPrefs()

    /** This phone's key, as the keystore keeps it between processes. */
    private val key: SecretKey = newKey()

    private val agents = SavedHost(
        id = "agents-id", label = "agents", host = "agents.example.com", port = 22, plaintext = true,
        sshUser = "me", sshPassword = "pw",
    )
    private val desk = SavedHost(
        id = "desk-id", label = "desk", host = "desk.example.com", port = 22, plaintext = true,
        sshUser = "me", sshPrivateKey = "-----BEGIN OPENSSH PRIVATE KEY-----\nabc\n", sshPassphrase = "words",
    )

    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    /** A store as a new process opens it, on a keystore that works. */
    private fun working() = HostStore(prefs, SecretBox { key })

    /** A keystore that cannot give its key the first [times] times it is asked, and then can. */
    private fun failing(times: Int, asked: AtomicInteger = AtomicInteger()) =
        SecretBox { if (asked.incrementAndGet() <= times) null else key }

    private fun HostStore.opened(id: String): SavedHost = withSecrets(find(id)!!)

    @Test
    fun aKeystoreThatFailsAtStartLosesNoSavedSecret() {
        working().apply { upsert(agents); upsert(desk) }

        // The next process starts on a keystore that is busy, and a host is saved (a rename).
        val busy = HostStore(prefs, failing(times = 1))
        busy.list()
        busy.upsert(busy.find("agents-id")!!.copy(label = "agents 2"))
        busy.upsert(SavedHost(id = "new-id", label = "new", host = "new.example.com", port = 7297, plaintext = true))

        val later = working()
        assertEquals("agents 2", later.find("agents-id")!!.label)
        assertEquals("pw", later.opened("agents-id").sshPassword)
        assertEquals(desk.sshPrivateKey, later.opened("desk-id").sshPrivateKey)
        assertEquals("words", later.opened("desk-id").sshPassphrase)
    }

    @Test
    fun aSecretThatCannotBeOpenedIsSaidSoAndTheNextTryOpensIt() {
        working().upsert(agents)
        val store = HostStore(prefs, failing(times = 1))

        val first = store.withSecrets(store.find("agents-id")!!)
        assertTrue(first.secretsUnreadable)
        assertEquals("", first.sshPassword)

        // The keystore is not given up on for the rest of the process: the next connection opens it.
        val second = store.withSecrets(store.find("agents-id")!!)
        assertFalse(second.secretsUnreadable)
        assertEquals("pw", second.sshPassword)
    }

    @Test
    fun theHostDialogSavingAHostWhoseSecretCouldNotBeOpenedKeepsIt() {
        working().upsert(agents)
        val store = HostStore(prefs, failing(times = 1))
        val shown = store.withSecrets(store.find("agents-id")!!)
        assertTrue(shown.secretsUnreadable)

        // The dialog shows an empty password and the person renames the host.
        val edited = asSavedHost(
            initial = shown,
            label = "renamed",
            parsed = HostAddressParser.parse("ssh://agents.example.com:22")!!,
            viaTailscale = false,
            sshUser = "me",
            sshPassword = shown.sshPassword,
        )
        store.upsert(edited)

        assertEquals("renamed", working().find("agents-id")!!.label)
        assertEquals("pw", working().opened("agents-id").sshPassword)
    }

    @Test
    fun theHostDialogEnteringANewSignInForAHostWhoseSecretsCannotBeOpenedReplacesThem() {
        // A key and its passphrase saved on another phone: this phone's keystore never opens them.
        working().upsert(desk)
        val otherKey = newKey()
        val phone = HostStore(prefs, SecretBox { otherKey })
        val shown = phone.withSecrets(phone.find("desk-id")!!)
        assertTrue(shown.secretsUnreadable)

        // As the connection's problem says: the person enters a sign-in again in Edit host, a
        // password this time, and the dialog saves what it shows.
        phone.upsert(
            asSavedHost(
                initial = shown,
                label = "desk",
                parsed = HostAddressParser.parse("ssh://desk.example.com:22")!!,
                viaTailscale = false,
                sshUser = "me",
                sshPassword = "pw-new",
            ),
        )

        val now = phone.withSecrets(phone.find("desk-id")!!)
        assertFalse("the old key still stops the connection", now.secretsUnreadable)
        assertEquals("pw-new", now.sshPassword)
        assertEquals("", now.sshPrivateKey)
        assertEquals("", now.sshPassphrase)
    }

    @Test
    fun listingFindingAndSavingHostsOpenNoSecret() {
        working().apply { upsert(agents); upsert(desk) }
        val asked = AtomicInteger()
        val store = HostStore(prefs, failing(times = Int.MAX_VALUE, asked))

        store.list()
        store.find("agents-id")
        store.upsert(store.find("desk-id")!!.copy(sshHostKey = "SHA256:abc"))
        store.delete("nothing-id")
        assertEquals(0, asked.get())

        // A connection asks for them.
        store.withSecrets(store.find("agents-id")!!)
        assertTrue(asked.get() > 0)

        val later = working()
        assertEquals("SHA256:abc", later.find("desk-id")!!.sshHostKey)
        assertEquals(desk.sshPrivateKey, later.opened("desk-id").sshPrivateKey)
        assertEquals("pw", later.opened("agents-id").sshPassword)
    }

    @Test
    fun aSecretChangedOrClearedIsWrittenAsIt() {
        working().apply { upsert(agents); upsert(desk) }
        val store = working()

        store.upsert(store.opened("agents-id").copy(sshPassword = "new"))
        // From a key to a password: the key and its passphrase go.
        store.upsert(store.opened("desk-id").copy(sshPrivateKey = "", sshPassphrase = "", sshPassword = "pw2"))

        val later = working()
        assertEquals("new", later.opened("agents-id").sshPassword)
        val deskNow = later.opened("desk-id")
        assertEquals("pw2", deskNow.sshPassword)
        assertEquals("", deskNow.sshPrivateKey)
        assertEquals("", deskNow.sshPassphrase)
    }

    @Test
    fun hostsSavedBeforeSecretsWereKeptSealedStillLoad() {
        // The stored form is unchanged: a v1: sealed text per secret, in the same JSON keys.
        val sealed = SecretBox { key }.seal("old-pw")
        assertTrue(sealed.startsWith("v1:"))
        prefs.edit().putString(
            "hosts",
            """[{"id":"a","label":"a","host":"a.example.com","port":22,"plaintext":true,"viaTailscale":false,
                "sshUser":"me","sshPassword":"$sealed","sshPrivateKey":"","sshPassphrase":"","sshHostKey":"SHA256:x"}]""",
        ).apply()

        val host = working().opened("a")
        assertEquals("old-pw", host.sshPassword)
        assertEquals("SHA256:x", host.sshHostKey)
        assertFalse(host.secretsUnreadable)
    }

    @Test
    fun aHostWithoutSecretsHasNothingStored() {
        working().upsert(SavedHost(id = "p", label = "p", host = "p.example.com", port = 7297, plaintext = true))
        val host = working().find("p")!!
        assertNull(host.stored)
        assertFalse(host.secretsUnreadable)
    }

    @Test
    fun otherAddressesAndTheSwitchSurviveASave() {
        val host = SavedHost(
            id = "o", label = "o", host = "mac.local", port = 7297, plaintext = true,
            fallbacks = listOf("ws://192.168.1.20:7297", "ws://100.92.1.2:7297"), tryOthers = false,
        )
        working().upsert(host)

        val later = working().find("o")!!
        assertEquals(listOf("ws://192.168.1.20:7297", "ws://100.92.1.2:7297"), later.fallbacks)
        assertFalse(later.tryOthers)
    }

    @Test
    fun aHostWithNoOtherAddressesWritesNeitherField() {
        working().upsert(SavedHost(id = "p", label = "p", host = "p.example.com", port = 7297, plaintext = true))

        val written = JSONArray(prefs.getString("hosts", null)).getJSONObject(0)
        assertFalse(written.has("fallbacks"))
        assertFalse(written.has("tryOthers"))
        val host = working().find("p")!!
        assertTrue(host.fallbacks.isEmpty())
        assertTrue(host.tryOthers)
    }

    @Test
    fun hostsSavedWithOtherAddressesAreReadAsTheyWereWritten() {
        // The stored form of the fields: a JSON list of address texts, and tryOthers only when off.
        prefs.edit().putString(
            "hosts",
            """[{"id":"a","label":"a","host":"mac.local","port":7297,"plaintext":true,"viaTailscale":false,
                "fallbacks":["ws://192.168.1.20:7297","","ssh://me@100.92.1.2:22"],"tryOthers":false}]""",
        ).apply()

        val host = working().find("a")!!
        assertEquals(listOf("ws://192.168.1.20:7297", "ssh://me@100.92.1.2:22"), host.fallbacks)
        assertFalse(host.tryOthers)
    }

    @Test
    fun theAddressThatWorkedLastIsKeptWithItsTimeAndGoneWithTheHost() {
        val store = working()
        store.upsert(SavedHost(id = "o", label = "o", host = "mac.local", port = 7297, plaintext = true))
        assertNull(store.lastRoute("o"))

        store.setLastRoute("o", "ws://192.168.1.20:7297", 1_234L)
        assertEquals("ws://192.168.1.20:7297" to 1_234L, working().lastRoute("o"))
        // Stored as the key and the time, under the host's own preference key.
        val raw = JSONObject(prefs.getString("route:o", null)!!)
        assertEquals("ws://192.168.1.20:7297", raw.getString("key"))
        assertEquals(1_234L, raw.getLong("at"))

        store.delete("o")
        assertNull(working().lastRoute("o"))
    }

    @Test
    fun theRoutesOfAHostAreItsOwnAddressThenTheOthersWithTheLastOneFirstWhileRecent() {
        val host = SavedHost(
            id = "o", label = "o", host = "mac.local", port = 7297, plaintext = true,
            fallbacks = listOf("ws://192.168.1.20:7297", "ws://100.92.1.2:7297"),
        )
        assertEquals(
            listOf("ws://mac.local:7297", "ws://192.168.1.20:7297", "ws://100.92.1.2:7297"),
            host.routes().map { it.key },
        )
        assertEquals(
            listOf("ws://100.92.1.2:7297", "ws://mac.local:7297", "ws://192.168.1.20:7297"),
            host.routes(lastKey = "ws://100.92.1.2:7297", lastAt = 1_000, now = 2_000).map { it.key },
        )
        assertEquals(listOf("ws://mac.local:7297"), host.copy(tryOthers = false).routes().map { it.key })
    }

    @Test
    fun theTerminalColoursAreKeptUnderTheirNameApartFromTheThemePreset() {
        assertEquals(TerminalColors.MatchApp, working().terminalColors())

        working().apply {
            setTerminalThemePreset(TerminalThemePreset.TokyoNight)
            setTerminalColors(TerminalColors.Dark)
        }
        assertEquals("dark", prefs.getString("terminal_colors", null))
        assertEquals(TerminalColors.Dark, working().terminalColors())
        assertEquals(TerminalThemePreset.TokyoNight, working().terminalThemePreset())

        // What an installed app stored, and a name nothing reads.
        prefs.edit().putString("terminal_colors", "light").apply()
        assertEquals(TerminalColors.Light, working().terminalColors())
        prefs.edit().putString("terminal_colors", "sepia").apply()
        assertEquals(TerminalColors.MatchApp, working().terminalColors())
    }

    @Test
    fun theKeyBarSettingsStartFromTheSwitchBeforeThemAndAreKeptUnderTheirOwnNames() {
        // A new install, and one upgraded from a line that never set the switch: always there, and
        // a desk keyboard hides it.
        assertEquals(KeyBarMode.Always, working().keyBarMode())
        assertTrue(working().keyBarDeskHides())
        // The old line's off hid the bar only with a desk keyboard; on (0.3.10's "Always shown") kept it.
        prefs.edit().putBoolean("key_bar_always", false).apply()
        assertEquals(KeyBarMode.Always, working().keyBarMode())
        assertTrue(working().keyBarDeskHides())
        prefs.edit().putBoolean("key_bar_always", true).apply()
        assertEquals(KeyBarMode.Always, working().keyBarMode())
        assertFalse(working().keyBarDeskHides())

        working().setKeyBarMode(KeyBarMode.Keyboard)
        assertEquals("keyboard", prefs.getString("key_bar_mode", null))
        assertEquals(KeyBarMode.Keyboard, working().keyBarMode())
        // An older build reads the switch, off for a bar that is not always there; what a desk
        // keyboard does, read from it until now, stays as it was.
        assertEquals(false, prefs.getBoolean("key_bar_always", true))
        assertFalse(working().keyBarDeskHides())
        working().setKeyBarDeskHides(true)
        working().setKeyBarMode(KeyBarMode.Always)
        assertEquals(true, prefs.getBoolean("key_bar_always", false))
        assertTrue(working().keyBarDeskHides())
        working().setKeyBarMode(KeyBarMode.Never)
        assertEquals(KeyBarMode.Never, working().keyBarMode())
    }

    /** Settings › Screen: phone-first defaults until chosen, and each choice kept under its own name. */
    @Test
    fun theScreenChoicesStartAtTheirDefaultsAndKeepWhatWasChosen() {
        assertEquals(ScreenPrefs(), working().screenPrefs())
        assertEquals(TopBarHide.KeyboardInFullScreenPrograms, working().screenPrefs().topBarHide)
        val chosen = ScreenPrefs(
            topBarHide = TopBarHide.Never,
            keyByKey = false,
            resize = false,
            paneEdge = PaneEdge.Terminal,
            keyBarInFullScreen = true,
            rotation = Rotation.Landscape,
        )
        working().setScreenPrefs(chosen)
        assertEquals(chosen, working().screenPrefs())
        assertEquals("never", prefs.getString("top_bar_hide", null))
        assertEquals("terminal", prefs.getString("pane_edge", null))
        assertEquals("landscape", prefs.getString("rotation", null))
        // A choice left alone is not stored, so it keeps following its default.
        prefs.edit().clear().apply()
        working().setScreenPrefs(ScreenPrefs(resize = false))
        assertFalse(prefs.contains("top_bar_hide"))
        assertFalse(prefs.contains("full_screen_key_by_key"))
        assertFalse(prefs.contains("pane_edge"))
        assertEquals(false, prefs.getBoolean("full_screen_resize", true))
        // An unknown value read back is the default, not a crash.
        prefs.edit().putString("top_bar_hide", "sideways").putString("pane_edge", "plaid").putString("rotation", "spinning").apply()
        assertEquals(ScreenPrefs(resize = false), working().screenPrefs())
    }

    /** An install that never chose, an upgraded one among them, gets keys; a choice is kept. */
    @Test
    fun autocorrectIsOffUntilThePersonTurnsItOn() {
        assertFalse(working().autocorrect())
        working().setAutocorrect(true)
        assertTrue(working().autocorrect())
        working().setAutocorrect(false)
        assertFalse(working().autocorrect())
    }

    /**
     * Each pill is stored on its own, the one order beside them for an older build. What a 212-era
     * build stored - the one order and the hidden keys - is read as it drew it and stored again in
     * pills, and an order an older build wrote after a downgrade is read in place of the stale pills.
     */
    @Test
    fun theKeyBarIsStoredPillByPillAndAnOlderBuildsOrderStillWins() {
        // A 212-era store: the palette taken off, the left pill and the key pill in one order.
        prefs.edit()
            .putString("keybar_order", "compose_input,escape,ctrl_c,tab,enter,ctrl,fn,paste,attach,slash,arrows,keyboard,resize_on_keyboard")
            .putString("keybar_hidden", "command_palette,shift,alt")
            .putString("keybar_groups", "fn")
            .apply()
        val old = working().keyArrangement()
        assertEquals(listOf(BarKey.ComposeInput), old.left)
        assertEquals(listOf(BarKey.Arrows, BarKey.Keyboard, BarKey.ResizeOnKeyboard), old.rest)
        assertEquals("compose_input", prefs.getString("keybar_left", null))
        assertEquals("arrows,keyboard,resize_on_keyboard", prefs.getString("keybar_rest", null))
        assertEquals(old, working().keyArrangement())

        // The palette in the middle and the left pill empty: stored as such, and read back as such.
        val moved = old.add(BarKey.CommandPalette, Pill.Keys).remove(BarKey.ComposeInput).add(BarKey.Keyboard, Pill.Keys)
        working().setKeyArrangement(moved)
        assertEquals("", prefs.getString("keybar_left", null))
        assertEquals(moved, working().keyArrangement())
        assertEquals(emptyList<BarKey>(), working().keyArrangement().shown(Pill.Left))
        // An older build reads the one order, every key of it there.
        assertEquals(moved.storedOrder(), prefs.getString("keybar_order", null))

        // Downgraded, the older build writes an order of its own; back up, that order is the bar.
        prefs.edit().putString("keybar_order", KeyArrangement().storedOrder()).putString("keybar_hidden", "shift,alt").apply()
        val back = working().keyArrangement()
        assertEquals(KeyArrangement(), back)
        assertEquals(KeyArrangement().storedPill(Pill.Left), prefs.getString("keybar_left", null))
    }
}

class SecretBoxTest {
    private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun aSecretOpensToWhatWasSealed() {
        val box = SecretBox { key }
        val sealed = box.seal("hunter2")
        assertTrue(sealed.startsWith("v1:"))
        assertEquals("hunter2", box.open(sealed))
        assertEquals("", box.seal(""))
        assertEquals("", box.open(""))
    }

    @Test
    fun aSecretThatCannotBeOpenedIsNullNotEmpty() {
        val sealed = SecretBox { key }.seal("hunter2")
        val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        // Another phone's key, text that was never sealed, and a keystore that is not there.
        assertNull(SecretBox { other }.open(sealed))
        assertNull(SecretBox { key }.open("plain text"))
        assertNull(SecretBox { null }.open(sealed))
    }

    @Test
    fun aKeystoreThatFailedIsAskedAgain() {
        val asked = AtomicInteger()
        val sealed = SecretBox { key }.seal("hunter2")
        val box = SecretBox { if (asked.incrementAndGet() == 1) null else key }
        assertNull(box.open(sealed))
        assertEquals("hunter2", box.open(sealed))
    }
}

/** SharedPreferences in memory, so the store runs on the JVM. */
private class MemoryPrefs : SharedPreferences {
    private val values = HashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = HashMap(values)
    override fun getString(key: String?, defValue: String?): String? = values[key!!] as String? ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        values[key!!] as MutableSet<String>? ?: defValues

    override fun getInt(key: String?, defValue: Int): Int = values[key!!] as Int? ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = values[key!!] as Long? ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = values[key!!] as Float? ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key!!] as Boolean? ?: defValue
    override fun contains(key: String?): Boolean = values.containsKey(key!!)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = HashMap<String, Any?>()
        private val removed = HashSet<String>()
        private var cleared = false

        private fun put(key: String?, value: Any?): SharedPreferences.Editor {
            changes[key!!] = value
            removed.remove(key)
            return this
        }

        override fun putString(key: String?, value: String?) = put(key, value)
        override fun putStringSet(key: String?, set: MutableSet<String>?) = put(key, set)
        override fun putInt(key: String?, value: Int) = put(key, value)
        override fun putLong(key: String?, value: Long) = put(key, value)
        override fun putFloat(key: String?, value: Float) = put(key, value)
        override fun putBoolean(key: String?, value: Boolean) = put(key, value)

        override fun remove(key: String?): SharedPreferences.Editor {
            changes.remove(key!!)
            removed.add(key)
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            cleared = true
            return this
        }

        override fun commit(): Boolean {
            if (cleared) values.clear()
            for (key in removed) values.remove(key)
            values.putAll(changes)
            return true
        }

        override fun apply() {
            commit()
        }
    }
}
