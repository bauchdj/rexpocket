package me.leaver.rexpocket.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Application
import android.app.UiAutomation
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.Desk
import me.leaver.rexpocket.core.Endpoint
import me.leaver.rexpocket.data.HostStore
import me.leaver.rexpocket.data.SavedHost
import me.leaver.rexpocket.terminal.TerminalFrame
import me.leaver.rexpocket.terminal.TerminalView
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The owner's report on pocket.212: "the new rexpocket doesn't appear to send letters normally to
 * nvim. i doesn't change to insert mode correctly." Here the emulator's own keyboard (Gboard on the
 * google_apis image, the phone's keyboard; AOSP LatinIME where an image has that instead)
 * types into real nvim, in a real shell, behind a real Rex on the CI runner, through the whole app:
 * the test taps the keyboard's keys on screen as a person does, so the keyboard itself decides what
 * it composes and commits. Esc is the key bar's. A fourth case types the same with key events sent
 * through Android's input pipeline, as a keyboard on the desk does.
 *
 * Each case: `i` must put nvim in insert mode at once, the words typed must be in the buffer, Esc
 * must leave insert mode, and `:w` must write exactly those words, read back through the pane once
 * nvim has quit. The workflow checks the files on the runner afterwards too.
 *
 * Needs a Rex the emulator reaches without TLS, and a directory on its machine for the files: the
 * instrumentation arguments rexHost, rexPort and typingDir (rex-real's `typing` job passes them).
 * Without them it is skipped. Screens are written to /data/local/tmp/typing-shots.
 */
@RunWith(AndroidJUnit4::class)
class RealNvimTypingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val args = InstrumentationRegistry.getArguments()
    private val endpoint = Endpoint(args.getString("rexHost").orEmpty(), args.getString("rexPort")?.toIntOrNull() ?: 7297, plaintext = true)
    private val dir = args.getString("typingDir").orEmpty()
    private val automation: UiAutomation get() = InstrumentationRegistry.getInstrumentation().uiAutomation
    private val content: View get() = compose.activity.findViewById<ViewGroup>(android.R.id.content)

    private lateinit var desk: Desk
    private lateinit var sid: String
    private lateinit var block: String
    private var model: RexViewModel? = null
    private var screenKeyboard: ScreenKeyboard? = null
    private var showImeBefore = ""
    private var madeAgain: Application.ActivityLifecycleCallbacks? = null

    @Before
    fun rex() {
        assumeTrue("rexHost, rexPort and typingDir name the Rex and the directory for the files", endpoint.host.isNotBlank() && dir.isNotBlank())
        check(ghosttyLoads()) { "libghostty is not here to draw the pane" }
        settleTheInstall()
        shell("mkdir -p $SHOTS")
        // The image's own keyboard, picked as a person's keyboard: Gboard, or AOSP LatinIME.
        val installed = shell("ime list -a -s").lines().map { it.trim() }.filter { it.isNotEmpty() }
        val latin = installed.firstOrNull { it.contains("inputmethod.latin/") }
            ?: throw AssertionError("no Latin keyboard on the emulator; installed: $installed")
        shell("ime enable $latin")
        shell("ime set $latin")
        val current = shell("settings get secure default_input_method").trim()
        check(current == latin) { "the emulator's keyboard is $current, not $latin; installed: $installed" }
        Log.i(TAG, "keyboard $latin")
        showImeBefore = shell("settings get secure show_ime_with_hard_keyboard").trim()
        // The keyboard's keys are read as nodes of its window, which it offers to accessibility clients.
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
        compose.runOnUiThread { compose.activity.edgeToEdgeAsTheApp() }
        desk = Desk(endpoint)
        runBlocking {
            desk.connect()
            val made = desk.newSession(tabs = 1)
            sid = made.first
            block = made.second.first().second
        }
    }

    @After
    fun stop() {
        madeAgain?.let { ApplicationProvider.getApplicationContext<Application>().unregisterActivityLifecycleCallbacks(it) }
        model?.let { compose.disconnectAll(it) }
        if (::desk.isInitialized) desk.close()
        if (showImeBefore == "0" || showImeBefore == "1") shell("settings put secure show_ime_with_hard_keyboard $showImeBefore")
    }

    // ---- The cases ----------------------------------------------------------------------------

    @Test
    fun aFreshInstallTypesIntoNvimKeyByKey() = recording("defaults") {
        launch(autocorrect = null)
        softKeyboardScenario(file = "defaults.txt", text = "hello world")
    }

    @Test
    fun withAutocorrectOnNvimStillGetsEachKey() = recording("autocorrect-on") {
        launch(autocorrect = true)
        softKeyboardScenario(file = "autocorrect-on.txt", text = "quick brown fox")
    }

    @Test
    fun withAutocorrectOffNvimGetsEachKey() = recording("autocorrect-off") {
        launch(autocorrect = false)
        softKeyboardScenario(file = "autocorrect-off.txt", text = "jumps over")
    }

    @Test
    fun aKeyboardOnTheDeskTypesIntoNvim() = recording("hardware") {
        launch(autocorrect = null)
        hardwareKeyboardScenario(file = "hardware.txt", text = "lazy dog")
    }

    // ---- The scenarios ------------------------------------------------------------------------

    private fun softKeyboardScenario(file: String, text: String) {
        shell("settings put secure show_ime_with_hard_keyboard 1")
        raiseTheRealKeyboard()
        val keys = ScreenKeyboard(automation, ::editor).also { screenKeyboard = it }
        Log.i(TAG, "$case: the keyboard's keys: ${keys.describe()}")
        if (case == "defaults") keys.remakeOnTap = 4
        // The keyboard is up at the shell first, as when a person starts nvim from it.
        startNvim(file)
        keys.type("i")
        awaitScreen("nvim is in insert mode after the keyboard's i") { "-- INSERT --" in it }
        shot("$case-1-insert")
        keys.type(text)
        awaitScreen("the words are in nvim's buffer as typed") { screen -> screen.lines().any { it.trimEnd() == text } }
        escapeFromTheKeyBar()
        awaitScreen("Esc leaves insert mode") { "-- INSERT --" !in it && it.lines().any { line -> line.trimEnd() == text } }
        shot("$case-2-normal")
        keys.type(":w")
        keys.enter()
        awaitScreen("nvim wrote the file") { "written" in it }
        shot("$case-3-written")
        keys.type(":q")
        keys.enter()
        awaitShell()
        assertFileReadsBack(file, text)
        Log.i(TAG, "$case: keys pressed again: ${keys.pressedAgain}")
    }

    private fun hardwareKeyboardScenario(file: String, text: String) {
        // A keyboard on the desk: the screen keyboard stays away, as Android has it by default.
        shell("settings put secure show_ime_with_hard_keyboard 0")
        // A tap on the pane, as a person gives it the keys; then the keys go wherever the app puts them.
        compose.onNodeWithTag(PANE_TAG).performTouchInput { click() }
        compose.waitForIdle()
        Log.i(TAG, "$case: keys go to ${focusName()}")
        // Each key the focused view is handed, in the log: a key lost on the way shows where.
        compose.runOnUiThread {
            compose.activity.currentFocus?.setOnKeyListener { view, keyCode, event ->
                Log.i(TAG, "$case: ${view.javaClass.simpleName} is handed ${KeyEvent.keyCodeToString(keyCode)} action ${event.action}")
                false
            }
        }
        startNvim(file)
        val keys = DeskKeyboard(automation)
        keys.type("i")
        awaitScreen("nvim is in insert mode after the desk keyboard's i (focus ${focusName()})") { "-- INSERT --" in it }
        shot("$case-1-insert")
        keys.type(text)
        awaitScreen("the words are in nvim's buffer as typed") { screen -> screen.lines().any { it.trimEnd() == text } }
        keys.press(KeyEvent.KEYCODE_ESCAPE)
        awaitScreen("Esc leaves insert mode") { "-- INSERT --" !in it && it.lines().any { line -> line.trimEnd() == text } }
        shot("$case-2-normal")
        keys.type(":w")
        keys.press(KeyEvent.KEYCODE_ENTER)
        awaitScreen("nvim wrote the file") { "written" in it }
        shot("$case-3-written")
        keys.type(":q")
        keys.press(KeyEvent.KEYCODE_ENTER)
        awaitShell()
        assertFileReadsBack(file, text)
    }

    // ---- The app and the program --------------------------------------------------------------

    private var case = ""

    /** The app as installed and opened on the runner's Rex, on the terminal of the new session. */
    private fun launch(autocorrect: Boolean?) {
        val app = freshApp()
        val host = SavedHost(id = HOST_ID, label = "runner", host = endpoint.host, port = endpoint.port, plaintext = true)
        val store = HostStore(app)
        store.upsert(host)
        store.setLastHost(host.id, terminalOpen = true)
        store.setLastSession(host.id, sid)
        autocorrect?.let(store::setAutocorrect)
        app.getSharedPreferences("rexpocket", android.content.Context.MODE_PRIVATE).edit()
            .putLong("update.checkedAt", System.currentTimeMillis()).commit()
        // The text size tip would sit over nvim's last rows.
        app.getSharedPreferences("terminal", android.content.Context.MODE_PRIVATE).edit()
            .putBoolean("pinch_hint_seen", true).commit()
        val m = launchedModel(compose, app)
        model = m
        // The emulator reports a keyboard on the desk, which takes the key bar away; keep it, as on a phone.
        compose.runOnUiThread { m.setKeyBarDeskHides(false) }
        show(app, m)
        // The shell's prompt is on the pane: it reads what is typed from now on.
        awaitScreen("the shell's prompt on the pane", 30_000) { it.isNotBlank() }
        Log.i(TAG, "$case: autocorrect ${m.autocorrect.value}")
    }

    /**
     * Waits until every broadcast sent so far has reached its receivers. The first case starts on an
     * emulator still handling the install it was just given, and as the system handles the app's
     * PACKAGE_ADDED it makes the activity again (rex-real runs 51137260992 and 51151799161: the
     * activity destroyed and made anew just after PermissionController and SdkSandboxManager handled
     * me.leaver.rexpocket's PACKAGE_ADDED, 5 and 10 s into the case). Left to come in the middle of a
     * case, that takes the keyboard down under the taps that type.
     */
    private fun settleTheInstall() {
        val started = SystemClock.elapsedRealtime()
        // It prints what it still waits on ("Test barrier failed due to …") as it goes, and returns once
        // nothing sent before it is left to deliver.
        shell(if (Build.VERSION.SDK_INT >= 34) "am wait-for-broadcast-barrier" else "am wait-for-broadcast-idle")
        Log.i(TAG, "broadcasts sent before the case delivered after ${SystemClock.elapsedRealtime() - started} ms")
    }

    /**
     * The app on the activity as MainActivity puts it there, and again on any activity Android makes
     * anew, edge to edge first, as MainActivity's onCreate does: a change it makes the activity again
     * for would otherwise leave an empty window, with the model and its connection still running
     * behind it (the case then waited 30 s for a pane that was no longer drawn).
     */
    private fun show(app: Application, m: RexViewModel) {
        val again = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (activity !is ComponentActivity) return
                Log.i(TAG, "$case: Android made the activity again; the app is put on it again")
                activity.edgeToEdgeAsTheApp()
                activity.showApp(m)
            }

            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        app.registerActivityLifecycleCallbacks(again)
        madeAgain = again
        compose.runOnUiThread { compose.activity.showApp(m) }
    }

    /** From one place, so saved state finds its values again after a recreation (see BackNavigationTest). */
    private fun ComponentActivity.showApp(m: RexViewModel) = setContent { RexPocketApp(m) }

    /** nvim on a fresh file in the runner's directory, started in the pane's shell. */
    private fun startNvim(file: String) {
        runBlocking { desk.type(sid, block, "cd '$dir' && rm -f '$file' && nvim --clean '$file'\n") }
        try {
            compose.awaitThat(30_000) { frame()?.alternateScreen == true && "~" in screenText() }
        } catch (e: AssertionError) {
            throw AssertionError("nvim did not start", e)
        }
        // Long enough for the keyboard to be asked again for a full-screen program; a person is slower.
        Thread.sleep(1_000)
        compose.waitForIdle()
    }

    private fun awaitShell() {
        try {
            compose.awaitThat(20_000) { frame()?.alternateScreen == false }
        } catch (e: AssertionError) {
            throw AssertionError("nvim did not quit", e)
        }
    }

    /** The file as the runner's shell reads it, on the pane: exactly the words typed. */
    private fun assertFileReadsBack(file: String, text: String) {
        runBlocking { desk.type(sid, block, "echo \"<<\$(cat '$file')>>\"\n") }
        awaitScreen("the file holds exactly the words typed") { screen -> screen.lines().any { it.trim() == "<<$text>>" } }
        shot("$case-4-file")
    }

    private fun escapeFromTheKeyBar() {
        compose.onAllNodes(hasText(compose.activity.getString(R.string.key_escape)) and hasAnyAncestor(hasTestTag(KEY_PILL_TAG)))[0]
            .performTouchInput { click() }
        compose.waitForIdle()
    }

    /** Raises the emulator's keyboard through the app's keyboard key, as KeyboardRowsTest does. */
    private fun raiseTheRealKeyboard() {
        if (!imeUp()) compose.onNodeWithContentDescription(compose.activity.getString(R.string.key_keyboard)).performTouchInput { click() }
        try {
            compose.awaitThat(15_000) { imeUp() }
        } catch (e: AssertionError) {
            throw AssertionError("the app did not raise the emulator's keyboard; focus ${focusName()}", e)
        }
        // Let the keyboard finish coming up before its keys are read.
        Thread.sleep(500)
    }

    private fun imeUp(): Boolean = ViewCompat.getRootWindowInsets(content)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private fun find(view: View): TerminalView? = when (view) {
        is TerminalView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
        else -> null
    }

    private fun frame(): TerminalFrame? {
        var found: TerminalView? = null
        compose.runOnUiThread { found = find(compose.activity.window.decorView) }
        return found?.session?.frame()
    }

    /** The pane's rows as the phone shows them. */
    private fun screenText(): String = frame()?.let { f -> (0 until f.rows).joinToString("\n") { f.rowText(it).trimEnd() } }.orEmpty()

    private fun awaitScreen(what: String, ms: Long = 10_000, condition: (String) -> Boolean) {
        try {
            compose.awaitThat(ms) { condition(screenText()) }
        } catch (e: AssertionError) {
            throw AssertionError(what, e)
        }
    }

    private fun focusName(): String {
        var name = ""
        compose.runOnUiThread { name = compose.activity.currentFocus?.javaClass?.simpleName ?: "nothing" }
        return name
    }

    /**
     * The focused editor as the keyboard finds it: the keyboard's commits land in its text before
     * the app sends them on, and the app asks the keyboard to start again by changing its input type
     * or options, or by moving the focus.
     */
    private data class Editor(val view: Int, val text: String, val inputType: Int, val imeOptions: Int, val windowFocus: Boolean)

    private fun editor(): Editor? = compose.runOnUiThread {
        (compose.activity.currentFocus as? EditText)?.let {
            Editor(System.identityHashCode(it), it.text.toString(), it.inputType, it.imeOptions, it.hasWindowFocus())
        }
    }

    // ---- Evidence -----------------------------------------------------------------------------

    private fun shell(command: String): String =
        automation.executeShellCommand(command).use { fd ->
            ParcelFileDescriptor.AutoCloseInputStream(fd).readBytes().decodeToString()
        }

    private fun shot(name: String) {
        shell("screencap -p $SHOTS/$name.png")
    }

    /** Runs a case; a failure carries the screen, the pane's text, the focus and the keyboard's keys. */
    private fun recording(name: String, block: () -> Unit) {
        case = name
        try {
            block()
        } catch (e: Throwable) {
            runCatching { shot("$name-failed") }
            val keys = runCatching { screenKeyboard?.describe() ?: ScreenKeyboard(automation, ::editor).describe() }.getOrElse { "unread: $it" }
            throw AssertionError(
                "$name: ${e.message}\n--- pane ---\n${runCatching { screenText() }.getOrDefault("")}\n--- focus ${runCatching { focusName() }.getOrDefault("?")}, " +
                    "autocorrect ${model?.autocorrect?.value}, keyboard up ${runCatching { imeUp() }.getOrDefault(false)}, " +
                    "keys pressed again ${screenKeyboard?.pressedAgain} ---\n--- keyboard ---\n$keys",
                e,
            )
        }
    }

    // ---- The keyboards ------------------------------------------------------------------------

    /**
     * The emulator's screen keyboard, pressed with taps on its window. Gboard and LatinIME offer each
     * key as a node of their window to an accessibility client (the instrumentation is one), named
     * by what it types or by what it does ("Symbols", "Letters", "Enter"). Where a keyboard offers
     * none, the keys are found on its QWERTY layout instead. [editor] reads the focused editor, where
     * each key's commit shows (see [press]).
     */
    private class ScreenKeyboard(private val automation: UiAutomation, private val editor: () -> Editor?) {
        /** A key as the keyboard names it, where it is, and whether that is inside the keyboard's window. */
        private data class Key(val label: String, val bounds: Rect, val inWindow: Boolean)

        private fun window(): AccessibilityWindowInfo? =
            automation.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }

        private fun nodes(): List<AccessibilityNodeInfo> {
            val root = window()?.root ?: return emptyList()
            val out = mutableListOf<AccessibilityNodeInfo>()
            fun walk(node: AccessibilityNodeInfo) {
                node.refresh()
                out += node
                for (i in 0 until node.childCount) node.getChild(i)?.let(::walk)
            }
            walk(root)
            return out
        }

        /**
         * The keys as the keyboard names them: nodes with a description (Gboard's keys, LatinIME's
         * virtual ones), else leaves with text. LatinIME's own key nodes are preferred where it has them.
         */
        private fun keys(): List<Key> {
            val area = window()?.let { w -> Rect().also(w::getBoundsInScreen) }
            val named = nodes().mapNotNull { node ->
                val label = node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                    ?: node.text?.toString()?.takeIf { it.isNotBlank() && node.childCount == 0 }
                label?.let {
                    val bounds = Rect().also(node::getBoundsInScreen)
                    node to Key(it, bounds, area?.contains(bounds.centerX(), bounds.centerY()) == true)
                }
            }
            val keys = named.filter { (node, _) -> node.className?.endsWith(".Key") == true }.ifEmpty { named }
            return keys.map { it.second }
        }

        /**
         * Whether the keyboard is tapped by its layout. Decided on the first press: no, once it
         * offers a key for what is wanted or for its switch; yes, if it has offered neither for 5 s
         * and then shows no keys at all. After a no, a read with no keys is a keyboard between
         * layouts, not one to tap by its layout; a navigation bar's label alone decides nothing.
         */
        private var byLayout: Boolean? = null

        /** The keys' area, for a keyboard that offers no node per key. */
        private fun keyboardArea(): Rect? {
            val all = nodes()
            val view = all.firstOrNull { it.viewIdResourceName?.endsWith(":id/keyboard_view") == true }
                ?: all.maxByOrNull { Rect().also(it::getBoundsInScreen).let { r -> r.width() * r.height() } }
            return view?.let { Rect().also(it::getBoundsInScreen) }
        }

        fun describe(): String =
            "window ${window()?.let { w -> Rect().also(w::getBoundsInScreen) }}; keys " +
                keys().joinToString(", ") { "${it.label}@${it.bounds.centerX()},${it.bounds.centerY()}" } + "; nodes " +
                nodes().joinToString(", ") {
                    "${it.className?.toString()?.substringAfterLast('.')}/${it.viewIdResourceName?.substringAfterLast('/')}" +
                        "[${it.contentDescription ?: ""}|${it.text ?: ""}]${Rect().also(it::getBoundsInScreen).toShortString()}"
                }

        fun type(text: String) {
            for (c in text) {
                press(Wanted.Typed(c))
            }
        }

        fun enter() = press(Wanted.Enter)

        /**
         * The key that types [wanted]. The lowest one of that name: Gboard's suggestion strip above
         * the keys names its words too, and a suggestion `i` is not the key `i`. Only a key inside
         * the keyboard's window: one Gboard is still building can be elsewhere for a moment.
         */
        private fun List<Key>.keyFor(wanted: Wanted): Key? = filter { it.inWindow && wanted.matches(it.label) }.maxByOrNull { it.bounds.centerY() }

        /**
         * Taps the key for [wanted]. Gboard can start its input again and build its keys anew while a
         * finger is on one: on a young emulator, Play services turns its own components off and on as
         * its flags arrive, and each change it makes to its package can restart Gboard. A tap whose
         * down and up straddle that is lost inside the keyboard. In rex-real 51200636210 the down on
         * `r`, Gboard's onStartInput and onCreateInputView, then the up, all within 54 ms, and nvim
         * got "hello wold" (51200648017: the second `l`, "helo world"). So a key counts once the
         * editor shows what it typed: its character added, or for Enter, the editor emptied. A key
         * is pressed again only when the editor shows nothing new, the focused editor, its window
         * focus, input type and options are as they were before the tap, and Gboard logged building
         * its keys anew between the tap's down and a second after its up. A layer switch that brings
         * no key is pressed again on the same evidence. At most [MAX_PRESSED_AGAIN] taps are pressed
         * again for a keyboard. Anything else fails at that key.
         */
        private fun press(wanted: Wanted) {
            // A keyboard that is still coming up, or changing its layout for a new field, offers
            // only its navigation bar for a moment, or no keys at all; one building its keys anew
            // can offer them where they are not yet (rex-real run 51217948229: a tap for `e` at
            // 109,138, on the app, just after Gboard's onCreateInputView). A key is tapped once it
            // stays where it is.
            var keys = keys()
            var steady = false
            val settle = SystemClock.uptimeMillis() + 5_000
            while (byLayout != true && SystemClock.uptimeMillis() < settle) {
                val offered = keys.keyFor(wanted) ?: keys.keyFor(wanted.otherLayer)
                if (offered != null) byLayout = false
                Thread.sleep(if (offered != null) STEADY_MS else 200)
                val again = keys()
                steady = offered != null && (again.keyFor(wanted) ?: again.keyFor(wanted.otherLayer)) == offered
                keys = again
                if (steady) break
            }
            if (byLayout == null) byLayout = keys.isEmpty()
            if (byLayout == true) {
                tapOnLayout(wanted)
                return
            }
            if (!steady) Log.i(TAG, "no key for $wanted or its switch stayed where it was for ${STEADY_MS} ms within 5 s")
            val key = keys.keyFor(wanted) ?: run {
                // On the other layer: letters and symbols each have the key to the other.
                val switch = keys.keyFor(wanted.otherLayer)
                    ?: throw AssertionError("no key for $wanted, nor one to switch to it, among ${keys.map { it.label }}")
                val tapped = tap(switch.bounds.centerX().toFloat(), switch.bounds.centerY().toFloat())
                var found: Key? = null
                val until = SystemClock.uptimeMillis() + 3_000
                while (found == null && SystemClock.uptimeMillis() < until) {
                    Thread.sleep(100)
                    val seen = keys().keyFor(wanted) ?: continue
                    Thread.sleep(STEADY_MS)
                    if (keys().keyFor(wanted) == seen) found = seen
                }
                found ?: run {
                    if (!keysRebuiltUnder(tapped)) {
                        throw AssertionError("no key for $wanted after switching layers, among ${keys().map { it.label }}")
                    }
                    pressAgain("${switch.label} for $wanted")
                    return press(wanted)
                }
            }
            // A character adds itself to the editor; Enter, pressed only after `:w` or `:q`, empties it.
            val before = editor()?.takeIf { wanted is Wanted.Typed || (wanted == Wanted.Enter && it.text.isNotEmpty()) }
            val tapped = tap(key.bounds.centerX().toFloat(), key.bounds.centerY().toFloat())
            if (before == null) return
            val after = editorAfter(before) ?: throw AssertionError("the focus left the editor under the tap on ${key.label}")
            if (after.text != before.text) {
                val typed = if (wanted is Wanted.Typed) before.text + wanted.char else ""
                if (after.text != typed) {
                    throw AssertionError("the tap on ${key.label} left '${after.text}' in the editor, which held '${before.text}'")
                }
                return
            }
            if (after != before) {
                throw AssertionError("the app changed its editor under the tap on ${key.label}, and the editor got nothing: $before, then $after")
            }
            if (!keysRebuiltUnder(tapped)) {
                throw AssertionError("the keyboard was tapped on ${key.label}, and the editor still holds '${before.text}'")
            }
            pressAgain("${key.label} after '${before.text}'")
            press(wanted)
        }

        /** The keys pressed again because Gboard built its keys anew under the first tap, and where. */
        val pressedAgain = mutableListOf<String>()

        private fun pressAgain(what: String) {
            if (pressedAgain.size == MAX_PRESSED_AGAIN) {
                throw AssertionError("Gboard built its keys anew under the tap on $what as well, after $pressedAgain")
            }
            pressedAgain += what
            Log.i(TAG, "Gboard built its keys anew under the tap on $what, which did nothing; pressing it again")
        }

        /** The editor once the keyboard's commit shows in its text, or as it is after [COMMIT_MS]. */
        private fun editorAfter(before: Editor): Editor? {
            val until = SystemClock.uptimeMillis() + COMMIT_MS
            var now = editor()
            while (now != null && now.text == before.text && SystemClock.uptimeMillis() < until) {
                Thread.sleep(20)
                now = editor()
            }
            return now
        }

        /**
         * Whether Gboard logged building its keys anew (`onCreateInputView`) between the down of
         * tap [n] and a second after its up, as logcat dates this keyboard's marks for the tap and
         * Gboard's line. A keyboard that logs no such line never has a tap pressed again, nor does
         * a tap whose marks the log no longer holds.
         */
        private fun keysRebuiltUnder(n: Int): Boolean {
            val lines = automation.executeShellCommand("logcat -d -v epoch -s $TAG:I GoogleInputMethodService:I").use { fd ->
                ParcelFileDescriptor.AutoCloseInputStream(fd).readBytes().decodeToString()
            }.lines()
            fun at(line: String): Long? = LOGGED_AT.find(line)?.let { it.groupValues[1].toLong() * 1_000 + it.groupValues[2].toLong() }
            val down = lines.lastOrNull { it.endsWith(": $marks$n down") }?.let(::at) ?: return false
            val up = lines.lastOrNull { it.endsWith(": $marks$n up") }?.let(::at) ?: return false
            return lines.any { "onCreateInputView" in it && at(it)?.let { t -> t in down..up + REBUILT_AFTER_UP_MS } == true }
        }

        private var onSymbols = false

        /** LatinIME's QWERTY rows: ten key widths, the second row half a key in, the third after Shift. */
        private fun tapOnLayout(wanted: Wanted) {
            val area = keyboardArea() ?: throw AssertionError("the keyboard has no window")
            fun at(column: Float, row: Int) = tap(area.left + area.width() * column / 10f, area.top + area.height() * (row + 0.5f) / 4f)
            if (wanted.symbol != onSymbols) {
                at(0.75f, 3) // ?123 or ABC
                onSymbols = wanted.symbol
                Thread.sleep(300)
            }
            val c = (wanted as? Wanted.Typed)?.char
            when {
                wanted == Wanted.Enter -> at(9.25f, 3)
                c == ' ' -> at(5f, 3)
                c == ':' -> at(5f, 2) // =\< * " ' : on the symbols' third row
                c != null && c in ROW1 -> at(ROW1.indexOf(c) + 0.5f, 0)
                c != null && c in ROW2 -> at(ROW2.indexOf(c) + 1f, 1)
                c != null && c in ROW3 -> at(ROW3.indexOf(c) + 2f, 2)
                else -> throw AssertionError("no place on the layout for $wanted")
            }
        }

        var remakeOnTap = -1
        private var taps = 0

        private fun probeShell(command: String): String =
            automation.executeShellCommand(command).use { fd -> ParcelFileDescriptor.AutoCloseInputStream(fd).readBytes().decodeToString() }

        private fun rebuilds(): Int = Regex("onCreateInputView").findAll(probeShell("logcat -d -s GoogleInputMethodService:I")).count()

        /** Probe only: Play services changes a component while the finger is down, as its own flags make it. */
        private fun remakeUnderTheFinger() {
            val before = rebuilds()
            val component = "com.google.android.gms/com.google.android.gms.auth.managed.ui.SetNewPasswordActivity"
            probeShell("pm enable $component")
            Thread.sleep(1_000)
            probeShell("pm disable $component")
            Thread.sleep(3_000)
            Log.i("RealNvimTypingTest", "probe: Gboard rebuilt its keys under the finger: ${rebuilds() > before}")
        }

        /**
         * This keyboard's tap marks. Each case's keyboard numbers its taps from 1 and the log holds
         * the earlier cases' marks, so a mark names its keyboard as well.
         */
        private val marks = "tap @${SystemClock.elapsedRealtime()} #"

        /** Taps at [x], [y], its down and up marked in the log for [keysRebuiltUnder]; returns the tap's number. */
        private fun tap(x: Float, y: Float): Int {
            val n = ++taps
            Log.i(TAG, "$marks$n down")
            val down = SystemClock.uptimeMillis()
            inject(MotionEvent.ACTION_DOWN, down, down, x, y)
            if (n == remakeOnTap) remakeUnderTheFinger()
            Thread.sleep(40)
            inject(MotionEvent.ACTION_UP, down, SystemClock.uptimeMillis(), x, y)
            Log.i(TAG, "$marks$n up")
            // About a person's pace, and room for the keyboard's own work between keys.
            Thread.sleep(150)
            return n
        }

        private fun inject(action: Int, down: Long, time: Long, x: Float, y: Float) {
            val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
            val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f }
            val event = MotionEvent.obtain(down, time, action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0)
            check(automation.injectInputEvent(event, true)) { "the tap at $x,$y was not taken" }
            event.recycle()
        }

        private sealed class Wanted(val symbol: Boolean) {
            abstract fun matches(label: String): Boolean

            /** The key to the layer this one is on. */
            val otherLayer: Wanted get() = if (symbol) ToSymbols else ToLetters

            data class Typed(val char: Char) : Wanted(char == ':') {
                override fun matches(label: String): Boolean = when (char) {
                    ' ' -> label.equals("Space", ignoreCase = true)
                    ':' -> label == ":" || label.equals("Colon", ignoreCase = true)
                    else -> label == char.toString()
                }
            }

            data object Enter : Wanted(false) {
                override fun matches(label: String): Boolean =
                    label.contains("Return", ignoreCase = true) || label.contains("Enter", ignoreCase = true)
            }

            data object ToSymbols : Wanted(false) {
                override fun matches(label: String): Boolean = label.startsWith("Symbol", ignoreCase = true) || label == "?123"
            }

            data object ToLetters : Wanted(true) {
                override fun matches(label: String): Boolean = label.startsWith("Letter", ignoreCase = true) || label == "ABC"
            }
        }

        private companion object {
            const val ROW1 = "qwertyuiop"
            const val ROW2 = "asdfghjkl"
            const val ROW3 = "zxcvbnm"

            /** A key's commit reaches the editor in about 100 ms on a busy emulator; this is ample. */
            const val COMMIT_MS = 5_000L

            /** Gboard restarts a few times as an emulator settles; more lost taps than this fail. */
            const val MAX_PRESSED_AGAIN = 2

            /** How long a key must stay where it is before it is tapped. */
            const val STEADY_MS = 100L

            /**
             * The up's mark follows Gboard's handling of the up, but Gboard logs onCreateInputView
             * after onStartInput, so a rebuild that began under the finger can log after the mark.
             */
            const val REBUILT_AFTER_UP_MS = 1_000L

            /** The time at the start of a `logcat -v epoch` line: seconds and milliseconds. */
            val LOGGED_AT = Regex("""^\s*(\d+)\.(\d{3})""")
        }
    }

    /** A keyboard on the desk: its key events go through Android's input pipeline to the focused window. */
    private class DeskKeyboard(private val automation: UiAutomation) {
        private val map = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)

        fun type(text: String) {
            val events = requireNotNull(map.getEvents(text.toCharArray())) { "no keys type $text" }
            for (event in events) send(event.action, event.keyCode, event.metaState)
        }

        fun press(keyCode: Int) {
            send(KeyEvent.ACTION_DOWN, keyCode, 0)
            send(KeyEvent.ACTION_UP, keyCode, 0)
        }

        private fun send(action: Int, keyCode: Int, meta: Int) {
            val now = SystemClock.uptimeMillis()
            val event = KeyEvent(now, now, action, keyCode, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
            check(automation.injectInputEvent(event, true)) { "the key $keyCode was not taken" }
            if (action == KeyEvent.ACTION_UP) Thread.sleep(80)
        }
    }

    private companion object {
        const val TAG = "RealNvimTypingTest"
        const val HOST_ID = "runner-rex"
        const val SHOTS = "/data/local/tmp/typing-shots"
    }
}
