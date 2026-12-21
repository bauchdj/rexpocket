package me.leaver.rexpocket.ui

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import me.leaver.rexpocket.core.Desk
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.ScriptedRex
import me.leaver.rexpocket.data.HostStore
import me.leaver.rexpocket.data.SavedHost
import org.junit.Assert.assertEquals

// The whole app on the fake Rex the scenarios in core run on (ScriptedRex), with a desk that made
// the sessions beforehand: RexPocketApp on the real RexViewModel and HostStore, connecting over a
// real socket. These tests run on the JVM with Robolectric and on a device.

internal typealias AppRule = AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>

/** True where libghostty is there to draw a pane: on a device, and on a computer that built it. */
internal fun ghosttyLoads(): Boolean = runCatching { System.loadLibrary("ghostty_jni") }.isSuccess

/** True when the test runs on the JVM under Robolectric, not on a device. */
internal val onRobolectric: Boolean get() = Build.FINGERPRINT == "robolectric"

private const val READ_CLIPBOARD_IN_BACKGROUND = "android.permission.READ_CLIPBOARD_IN_BACKGROUND"

/**
 * Runs [block] holding READ_CLIPBOARD_IN_BACKGROUND, adopted from the shell, so that the clipboard
 * reads in it do not depend on the window focus. From Android 13 a copy brings up the system's
 * copied overlay, which takes the focus, and only the app in focus may read the clipboard
 * ("Denying clipboard access ... not in focus"); on the API 34 emulator the focus sometimes does
 * not come back for more than 30 s. The read is still the real one: only the focus rule is lifted.
 * The JVM has no such rule and no shell.
 */
internal fun <T> clipboardInBackground(context: Context, block: () -> T): T {
    if (onRobolectric || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return block()
    val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
    ui.adoptShellPermissionIdentity(READ_CLIPBOARD_IN_BACKGROUND)
    try {
        check(context.checkSelfPermission(READ_CLIPBOARD_IN_BACKGROUND) == PackageManager.PERMISSION_GRANTED) {
            "the shell did not lend $READ_CLIPBOARD_IN_BACKGROUND"
        }
        return block()
    } finally {
        ui.dropShellPermissionIdentity()
    }
}

/**
 * True on the JVM under Robolectric, where a text field in a dialog never idles and the phone has
 * no biometric service: the tests that need either run on a device.
 */
internal val onRobolectricApp: Boolean get() = android.os.Build.FINGERPRINT == "robolectric"

/** The app, with nothing stored yet: the preferences every setting is read from, emptied. */
internal fun freshApp(): Application {
    val app = ApplicationProvider.getApplicationContext<Application>()
    app.getSharedPreferences("rexpocket", Context.MODE_PRIVATE).edit().clear().commit()
    // The home's seen marks and filter (HomeMarks), which a pane id from an earlier test would match.
    app.getSharedPreferences("home_marks", Context.MODE_PRIVATE).edit().clear().commit()
    // The terminal's own: whether the pinch hint was seen.
    app.getSharedPreferences("terminal", Context.MODE_PRIVATE).edit().clear().commit()
    return app
}

internal class RexOnDesk(
    /** The label of each session the desk makes, in order; each has two tabs. */
    labels: List<String> = listOf("build", "deploy"),
    /** The saved host's id and name; a second host on another Rex takes others. */
    hostId: String = "desk-host",
    hostLabel: String = "desk",
) : AutoCloseable {
    val rex = ScriptedRex()
    private val desk = Desk(rex.endpoint)

    /** Each session the desk made, in order. */
    val ids: List<String>

    init {
        ids = runBlocking {
            desk.connect()
            labels.map { label ->
                desk.newSession(tabs = 2).first.also { desk.rename(it, label) }
            }
        }
    }

    /** The labels of [session]'s tabs, in order. */
    fun tabs(session: String): List<String> = runBlocking { desk.view(session).windows.map { it.label } }

    /** The ids of [session]'s tabs, in order. */
    fun tabIds(session: String): List<String> = runBlocking { desk.view(session).windows.map { it.id } }

    /** The id of the pane of [session]'s tab number [index]. */
    fun paneOf(session: String, index: Int): String = runBlocking { desk.view(session).windows[index].blocks.first().id }

    /** Ends [session] at the desk. */
    fun end(session: String) = runBlocking { desk.destroy(session) }

    val host = SavedHost(id = hostId, label = hostLabel, host = "127.0.0.1", port = rex.endpoint.port, plaintext = true)

    /**
     * The app as it is after an earlier run: this host saved, and the home the person left it on,
     * or with [lastSession] the terminal on that session. No update check, which would ask GitHub.
     */
    fun saveFor(app: Application, lastSession: String? = null): HostStore {
        val store = HostStore(app)
        store.upsert(host)
        store.setLastHost(host.id, terminalOpen = lastSession != null)
        if (lastSession != null) store.setLastSession(host.id, lastSession)
        app.getSharedPreferences("rexpocket", Context.MODE_PRIVATE).edit()
            .putLong("update.checkedAt", System.currentTimeMillis()).commit()
        return store
    }

    private val stores = mutableListOf<() -> Unit>()

    /** The app's view model on a store of its own, which [close] clears before the Rex goes. */
    fun launch(compose: AppRule, app: Application, recreated: Boolean = false): RexViewModel {
        val store = ViewModelStore()
        stores += { compose.runOnUiThread { store.clear() } }
        return launchedModel(compose, app, store, recreated)
    }

    override fun close() {
        stores.forEach { it() }
        desk.close()
        rex.close()
    }
}

/**
 * A view model as Android makes one on a fresh start: the one the activity's store keeps, which is
 * cleared with the activity, or the one in [store]; restored as MainActivity restores it, which
 * connects the hosts that were connected. [recreated] is a start after Android closed the app.
 */
internal fun launchedModel(
    compose: AppRule,
    app: Application,
    store: ViewModelStore = compose.activity.viewModelStore,
    recreated: Boolean = false,
): RexViewModel {
    lateinit var model: RexViewModel
    compose.runOnUiThread {
        // A factory of its own: AndroidViewModelFactory.getInstance keeps the first Application it
        // was given for the whole JVM, and Robolectric makes a new one for each test, so a later
        // test's model would read and write an earlier test's preferences.
        model = ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory(app))[RexViewModel::class.java]
        model.restore(recreated)
    }
    return model
}

/** Waits until [model]'s host with the id [hostId] is live and has [session] in its list. */
internal fun AppRule.awaitLive(model: RexViewModel, hostId: String, session: String) {
    try {
        awaitThat {
            val st = model.hostStates.value[hostId]
            st != null && st.phase == Phase.Live && st.sessions.any { it.id == session }
        }
    } catch (e: Throwable) {
        val st = model.hostStates.value[hostId]
        throw AssertionError("not live on $session: ${st?.phase} ${st?.problem} sessions=${st?.sessions?.map { it.id }}", e)
    }
    waitForIdle()
}

/**
 * Waits for [condition], letting the main thread run in between. Compose's own waitUntil does not
 * always let Robolectric's main looper run what the network posted to it once a touch went in.
 * Unlike waitUntil it does not move the test's clock: a screen that waits in composition (a
 * `delay` in a LaunchedEffect) gets there only when [condition] advances `mainClock`.
 */
internal fun AppRule.awaitThat(ms: Long = CONNECT_MS, condition: () -> Boolean) {
    val until = System.currentTimeMillis() + ms
    while (true) {
        waitForIdle()
        if (condition()) return
        if (System.currentTimeMillis() > until) throw AssertionError("still waiting after $ms ms")
        Thread.sleep(20)
    }
}

/** Watches [model] for [ms] and fails as soon as the terminal comes up. */
internal fun AppRule.assertStaysHome(model: RexViewModel, ms: Long = 2_000) {
    val until = System.currentTimeMillis() + ms
    while (System.currentTimeMillis() < until) {
        waitForIdle()
        assertEquals("the app went to the terminal on its own", Route.Home, model.terminalUi.value.route)
        Thread.sleep(50)
    }
}

internal const val CONNECT_MS = 15_000L

/**
 * Whether the sheet row whose label is [label] ends in a chevron, the mark of a row that opens
 * another page: the chevron's nearest clickable ancestor is the row, and that row holds the label.
 */
internal fun AppRule.rowHasChevron(label: String): Boolean {
    val chevrons = onAllNodes(androidx.compose.ui.test.hasTestTag(ROW_CHEVRON_TAG), useUnmergedTree = true).fetchSemanticsNodes()
    fun texts(node: androidx.compose.ui.semantics.SemanticsNode): List<String> =
        node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }.orEmpty().map { it.text } +
            node.children.flatMap(::texts)
    return chevrons.any { chevron ->
        val row = generateSequence(chevron.parent) { it.parent }
            .firstOrNull { androidx.compose.ui.semantics.SemanticsActions.OnClick in it.config } ?: return@any false
        label in texts(row)
    }
}

/** Drops every connection of [model], as a test's end does before its Rex goes. */
internal fun AppRule.disconnectAll(model: RexViewModel) {
    runOnUiThread { model.hosts.value.forEach { model.disconnect(it.id) } }
}
