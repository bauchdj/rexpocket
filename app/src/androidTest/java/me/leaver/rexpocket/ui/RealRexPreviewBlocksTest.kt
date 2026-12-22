package me.leaver.rexpocket.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.ParcelFileDescriptor
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import me.leaver.rexpocket.core.Desk
import me.leaver.rexpocket.core.Endpoint
import me.leaver.rexpocket.core.RexClient
import me.leaver.rexpocket.data.HostStore
import me.leaver.rexpocket.data.SavedHost
import me.leaver.rexpocket.terminal.TerminalFrame
import me.leaver.rexpocket.terminal.TerminalView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * The blocks Rex 1.1.0 added, on the phone: a Viewer (`com.superlogical.viewer.file`) and a File
 * browser (`com.superlogical.fs.browser`). Both declare `ui: terminal`: Rex draws them into terminal
 * cells, so the phone should show them as ordinary panes. Each case makes one at the desk, beside
 * a shell, from a client of its own that then lets the block go (so it has no owner and the phone's
 * size applies, as for a pane a desk made and left), opens the app on it and waits for the phone's
 * own pane to show what the block draws. A third case is the home: the app connects to this Rex
 * and lists the session.
 *
 * Runs only against Rex's preview channel, on the emulator, with real libghostty: the instrumentation
 * arguments rexChannel=preview, rexHost, rexPort and previewDir (a directory on Rex's machine where
 * the cases write their files), which rex-real's `typing` job passes when rex-preview.yml runs it.
 * Screens are written to /data/local/tmp/preview-shots, on success too: they are the evidence.
 */
@RunWith(AndroidJUnit4::class)
class RealRexPreviewBlocksTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val args = InstrumentationRegistry.getArguments()
    private val endpoint = Endpoint(args.getString("rexHost").orEmpty(), args.getString("rexPort")?.toIntOrNull() ?: 7297, plaintext = true)
    private val dir = args.getString("previewDir").orEmpty()

    private lateinit var desk: Desk
    private lateinit var opener: RexClient
    private lateinit var sid: String
    private lateinit var shellBlock: String
    private var model: RexViewModel? = null
    private var case = ""
    private var block: String? = null

    @Before
    fun rex() {
        assumeTrue(
            "rexChannel=preview, rexHost and previewDir name Rex's preview and a directory on its machine",
            args.getString("rexChannel") == "preview" && endpoint.host.isNotBlank() && dir.isNotBlank(),
        )
        check(ghosttyLoads()) { "libghostty is not here to draw the pane" }
        shell("mkdir -p $SHOTS")
        compose.runOnUiThread { compose.activity.edgeToEdgeAsTheApp() }
        desk = Desk(endpoint)
        opener = RexClient(apiRevision = OPENER_API_REVISION)
        runBlocking {
            desk.connect()
            val made = desk.newSession(tabs = 1)
            sid = made.first
            shellBlock = made.second.first().second
            opener.connect(endpoint)
            // Rex 1.1.0 refuses session.new_split from a client not attached to the session.
            opener.call("session.attach", JSONObject().put("session_id", sid))
        }
    }

    @After
    fun stop() {
        model?.let { compose.disconnectAll(it) }
        if (::opener.isInitialized) opener.close()
        if (::desk.isInitialized) desk.close()
    }

    // ---- The cases ----------------------------------------------------------------------------

    @Test
    fun theHomeListsTheSessionsOfThisRex() = recording("home") {
        val m = launch(terminalOpen = false)
        compose.awaitLive(m, HOST_ID, sid)
        shot("home")
    }

    /** A text file opened with `session.open_items`: Rex picks the Viewer, the phone shows the file. */
    @Test
    fun aViewerOpenedOnATextFileShowsTheFileOnThePhone() = recording("viewer") {
        val files = writeFiles()
        val opened = runBlocking {
            opener.call(
                "session.open_items",
                JSONObject()
                    .put("session_id", sid)
                    .put("opener", shellBlock)
                    .put("items", JSONArray().put(JSONObject().put("kind", "file").put("path", "$files/$VIEWER_FILE"))),
                OPEN_MS,
            )
        }
        Log.i(TAG, "viewer: open_items answered $opened")
        assertEquals("the block Rex chose for a text file (mime ${opened.optString("mime")})", VIEWER_FLAVOR, opened.getString("flavor"))
        block = opened.getString("block_id")
        letGo(block!!)
        showOnThePhone(block!!, VIEWER_FLAVOR)
        awaitScreen("the phone's pane shows the file's lines") { screen -> VIEWER_LINES.all { it in screen } }
        awaitFullPane(VIEWER_HINT)
        shot("viewer")
    }

    /** A File browser split beside the shell, on a directory: the phone shows what is in it. */
    @Test
    fun aFileBrowserShowsItsDirectoryOnThePhone() = recording("browser") {
        openBrowser()
        awaitFullPane(BROWSER_HINT)
        shot("browser")
    }

    /**
     * The browser's folder icon is a Nerd Font private-use character (U+F07B), which the phone's
     * system monospace lacks: it was a missing-glyph box. Its cell, as the pane draws it, must have
     * the ink of the bundled Nerd Font symbols, not the box's.
     */
    @Test
    fun aFileBrowsersFolderIconIsDrawnNotMissing() = recording("icons") {
        openBrowser()
        val (cell, size) = paneCell(FOLDER_ICON)
        val drawn = ink(cell)
        val symbols = ink(alone(Typeface.createFromAsset(compose.activity.assets, SYMBOLS_ASSET), size))
        val missing = ink(alone(Typeface.MONOSPACE, size))
        shot("icons")
        assertTrue("the symbols font draws U+F07B as the missing glyph is drawn, so this tells nothing", overlap(symbols, missing) < 0.8)
        val asSymbols = overlap(drawn, symbols)
        val asMissing = overlap(drawn, missing)
        assertTrue("the folder icon's cell: like the symbols font $asSymbols, like the missing glyph $asMissing", asSymbols > 0.5 && asSymbols > asMissing)
    }

    /** Splits a File browser beside the shell, on the cases' directory, and shows it on the phone with its entries. */
    private fun openBrowser() {
        val files = writeFiles()
        val split = runBlocking {
            opener.call(
                "session.new_split",
                JSONObject()
                    .put("session_id", sid)
                    .put("anchor_id", shellBlock)
                    .put("direction", "vertical")
                    .put("side", "after")
                    .put("focus", true)
                    .put(
                        "layout",
                        JSONObject().put(
                            "block",
                            JSONObject().put("flavor", BROWSER_FLAVOR).put("options", JSONObject().put("working_dir", "$files/$BROWSER_TREE")),
                        ),
                    ),
                OPEN_MS,
            )
        }
        Log.i(TAG, "browser: new_split answered $split")
        block = split.getJSONArray("block_ids").getString(0)
        letGo(block!!)
        showOnThePhone(block!!, BROWSER_FLAVOR)
        awaitScreen("the phone's pane lists the directory") { screen -> BROWSER_ENTRIES.all { it in screen } }
    }

    // ---- The files, the app and the pane ------------------------------------------------------

    /** The opener owns the block it made; it lets it go, so the block takes the size of whoever shows it. */
    private fun letGo(block: String) {
        runBlocking {
            opener.call("session.disown_block", JSONObject().put("session_id", sid).put("block_ids", JSONArray().put(block)))
        }
    }

    /**
     * Writes the cases' files on Rex's machine through the session's shell, and waits until the
     * shell says they are there. Returns their directory.
     */
    private fun writeFiles(): String {
        val nonce = System.nanoTime()
        val files = "$dir/$case-$nonce"
        val lines = VIEWER_LINES.joinToString(" ") { "'$it'" }
        // The shell prints "ready-<nonce>" only when it ran the line: the line itself has it split.
        val line = "mkdir -p '$files/$BROWSER_TREE/${BROWSER_ENTRIES[1].trimEnd('/')}' && " +
            "printf '%s\\n' $lines > '$files/$VIEWER_FILE' && : > '$files/$BROWSER_TREE/${BROWSER_ENTRIES[0]}' && echo \"rea\"\"dy-$nonce\"\n"
        runBlocking { desk.type(sid, shellBlock, line) }
        compose.awaitThat(20_000) { runBlocking { desk.screen(sid, shellBlock) }.lines().any { it.trim() == "ready-$nonce" } }
        return files
    }

    /** The app as installed and opened on this Rex, on the session's terminal, or on the home. */
    private fun launch(terminalOpen: Boolean): RexViewModel {
        val app = freshApp()
        val host = SavedHost(id = HOST_ID, label = "runner", host = endpoint.host, port = endpoint.port, plaintext = true)
        val store = HostStore(app)
        store.upsert(host)
        store.setLastHost(host.id, terminalOpen = terminalOpen)
        store.setLastSession(host.id, sid)
        app.getSharedPreferences("rexpocket", android.content.Context.MODE_PRIVATE).edit()
            .putLong("update.checkedAt", System.currentTimeMillis()).commit()
        // The text size tip would sit over the pane's last rows.
        app.getSharedPreferences("terminal", android.content.Context.MODE_PRIVATE).edit()
            .putBoolean("pinch_hint_seen", true).commit()
        val m = launchedModel(compose, app)
        model = m
        compose.setContent { RexPocketApp(m) }
        return m
    }

    /** Opens the app on the session; Rex focused the new block, so the phone shows it. */
    private fun showOnThePhone(block: String, flavor: String) {
        val m = launch(terminalOpen = true)
        try {
            compose.awaitThat(30_000) { m.hostStates.value[HOST_ID]?.view?.focusedBlock()?.id == block }
        } catch (e: AssertionError) {
            throw AssertionError("the phone does not show the new block $block", e)
        }
        assertEquals("the flavor the phone holds for the shown pane", flavor, m.hostStates.value[HOST_ID]?.view?.focusedBlock()?.flavor)
    }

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

    /**
     * A cell of the terminal font as `TerminalView.measureFont` measures it: its paint, one
     * column's width, its height and baseline, and how many [columns] the character takes.
     */
    private class CellSize(val paint: Paint, val width: Float, val height: Float, val baseline: Float, val columns: Int) {
        val span: Float get() = width * columns
    }

    private fun cellSize(view: TerminalView, columns: Int): CellSize {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isSubpixelText = true
            typeface = view.typeface
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, view.fontSizeSp, view.resources.displayMetrics)
        }
        val metrics = paint.fontMetrics
        return CellSize(paint, paint.measureText("M"), ceil(metrics.descent - metrics.ascent), -metrics.ascent, columns)
    }

    /** The first cell of the pane whose text starts with [point], as the pane draws it, with the cell's size. */
    private fun paneCell(point: Int): Pair<Bitmap, CellSize> {
        var found: Pair<Bitmap, CellSize>? = null
        compose.runOnUiThread {
            val view = find(compose.activity.window.decorView) ?: return@runOnUiThread
            val frame = view.screenFrame() ?: return@runOnUiThread
            val i = (0 until frame.rows * frame.columns).firstOrNull { !frame.isBlank(it) && frame.cellText(it).codePointAt(0) == point }
                ?: return@runOnUiThread
            val size = cellSize(view, max(1, frame.width(i)))
            val whole = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(whole))
            val left = (i % frame.columns * size.width).toInt()
            val top = (i / frame.columns * size.height - view.hiddenTopPx(frame)).toInt()
            found = Bitmap.createBitmap(
                whole, left, top,
                ceil(size.span).toInt().coerceAtMost(whole.width - left),
                ceil(size.height).toInt().coerceAtMost(whole.height - top),
            ) to size
        }
        return found ?: throw AssertionError("no cell of the phone's pane holds U+${point.toString(16).uppercase()}:\n${screenText()}")
    }

    /** The folder icon drawn with [typeface] alone, white on black, as the pane draws a cell of [size]. */
    private fun alone(typeface: Typeface, size: CellSize): Bitmap {
        val bitmap = Bitmap.createBitmap(ceil(size.span).toInt(), ceil(size.height).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.BLACK) }
        val paint = Paint(size.paint).apply {
            this.typeface = typeface
            color = Color.WHITE
        }
        val text = String(Character.toChars(FOLDER_ICON))
        // TerminalView squeezes a glyph wider than its cell the same way.
        val advance = paint.measureText(text)
        if (advance > size.span * 1.02f) canvas.scale(size.span / advance, 1f, 0f, size.baseline)
        canvas.drawText(text, 0f, size.baseline, paint)
        return bitmap
    }

    /** Which pixels of [bitmap] are ink: those away from its most common colour, the background. */
    private class Ink(val width: Int, val height: Int, val set: BooleanArray)

    private fun ink(bitmap: Bitmap): Ink {
        val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
        val background = pixels.toList().groupingBy { it }.eachCount().maxBy { it.value }.key
        fun away(p: Int) = max(
            max(abs(Color.red(p) - Color.red(background)), abs(Color.green(p) - Color.green(background))),
            abs(Color.blue(p) - Color.blue(background)),
        ) > INK_DISTANCE
        return Ink(bitmap.width, bitmap.height, BooleanArray(pixels.size) { away(pixels[it]) })
    }

    /** The share of the ink of [a] and [b] that both have, over the cell they share; 0 with no ink. */
    private fun overlap(a: Ink, b: Ink): Double {
        var both = 0
        var either = 0
        for (y in 0 until minOf(a.height, b.height)) {
            for (x in 0 until minOf(a.width, b.width)) {
                val inA = a.set[y * a.width + x]
                val inB = b.set[y * b.width + x]
                if (inA && inB) both++
                if (inA || inB) either++
            }
        }
        return if (either == 0) 0.0 else both.toDouble() / either
    }

    /**
     * The block draws at the phone's size: its key hints, which it keeps on its last row, are on
     * the pane's last row. A block still at the size it started with leaves them higher up.
     */
    private fun awaitFullPane(hint: String) =
        awaitScreen("the block fills the phone's pane, its key hints ('$hint') on the last row", 15_000) { screen ->
            hint in screen.lines().last()
        }

    private fun awaitScreen(what: String, ms: Long = 30_000, condition: (String) -> Boolean) {
        try {
            compose.awaitThat(ms) { condition(screenText()) }
        } catch (e: AssertionError) {
            throw AssertionError(what, e)
        }
    }

    // ---- Evidence -----------------------------------------------------------------------------

    private fun shell(command: String): String =
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).use { fd ->
            ParcelFileDescriptor.AutoCloseInputStream(fd).readBytes().decodeToString()
        }

    private fun shot(name: String) {
        shell("screencap -p $SHOTS/$name.png")
    }

    /**
     * Runs a case; a failure carries the screen, the phone's pane and what Rex itself holds for the
     * block, so a pane the phone does not draw tells apart from a block that drew nothing.
     */
    private fun recording(name: String, body: () -> Unit) {
        case = name
        try {
            body()
        } catch (e: Throwable) {
            runCatching { shot("$name-failed") }
            val rexSide = block?.let { b -> runCatching { runBlocking { desk.screen(sid, b) } }.getOrElse { "unread: $it" } } ?: "no block"
            val shown = model?.hostStates?.value?.get(HOST_ID)?.view?.focusedBlock()
            throw AssertionError(
                "$name: ${e.message}\n--- phone's pane (${shown?.id} ${shown?.flavor}) ---\n${runCatching { screenText() }.getOrDefault("")}" +
                    "\n--- Rex's screen of $block ---\n$rexSide",
                e,
            )
        }
    }

    private companion object {
        const val TAG = "RealRexPreviewBlocksTest"
        const val HOST_ID = "runner-rex"
        const val SHOTS = "/data/local/tmp/preview-shots"
        const val OPEN_MS = 30_000L
        /** Rex 1.1.0: "method session.open_items needs API revision 59". The phone itself asks for 19. */
        const val OPENER_API_REVISION = 59
        const val VIEWER_FLAVOR = "com.superlogical.viewer.file"
        const val BROWSER_FLAVOR = "com.superlogical.fs.browser"
        const val VIEWER_FILE = "viewer-probe.txt"
        val VIEWER_LINES = listOf("viewer probe, the first line", "and the second line under it")
        const val BROWSER_TREE = "tree"
        // Short: a phone's narrow pane may cut long names in the browser's name column.
        val BROWSER_ENTRIES = listOf("probe-a.txt", "probe-d/")

        /**
         * Words of each block's key hints that a phone's width still shows. On the emulator's
         * pane the Viewer keeps `tab hex · i details · w wrap · # numbers · q close` (preview run
         * 51158135017; `r reload` is one it leaves out) and the File browser
         * `enter open · h up · / filter · y copy path · q close`.
         */
        const val VIEWER_HINT = "numbers"
        const val BROWSER_HINT = "filter"

        /** Nerd Fonts' folder icon, which the File browser draws before a directory's name. */
        const val FOLDER_ICON = 0xF07B

        /** The font the app draws icons from that the terminal font lacks (`NerdSymbols.ASSET`). */
        const val SYMBOLS_ASSET = "fonts/SymbolsNerdFontMono-Regular.ttf"

        /** How far, in any channel, a pixel is from the background to count as ink. */
        const val INK_DISTANCE = 64
    }
}
