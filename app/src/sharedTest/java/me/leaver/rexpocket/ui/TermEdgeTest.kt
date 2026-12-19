package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The terminal's own features end to end, from the menu to what reaches Rex: Insert path over
 * ScriptedRex's `list_dir`, which lists the computer's own home on the JVM. JVM only, where that
 * home can be written to.
 */
@RunWith(AndroidJUnit4::class)
class TermEdgeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val desk = RexOnDesk()
    private var made: File? = null

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    @After
    fun stop() {
        desk.close()
        made?.deleteRecursively()
    }

    private fun onTerminal(): RexViewModel {
        val app = freshApp()
        desk.saveFor(app, lastSession = desk.ids[0])
        val m = desk.launch(compose, app)
        compose.setContent { RexPocketApp(m) }
        compose.awaitThat {
            val ui = m.terminalUi.value
            ui.route == Route.Term && ui.pocket.view?.focusedBlock() != null
        }
        return m
    }

    /** The row of the sheet called [name]: a folder that opens or a file that is typed. */
    private fun entry(name: String): SemanticsNodeInteraction = compose.onNode(hasText(name) and hasClickAction())

    /** Insert path showing [folder] as its heading, with [name] listed in it. */
    private fun awaitFolder(folder: String, name: String) = compose.awaitThat {
        compose.onAllNodes(hasContentDescription(folder)).fetchSemanticsNodes().isNotEmpty() &&
            compose.onAllNodes(hasText(name) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
    }

    /**
     * Insert path from the ⋮ menu: it starts at the program's folder (the home here, its heading
     * `~`), opens a folder with a quote and a space in its name, goes Up and back, and types a file
     * whose name has a space and a `$` as one shell word: under the home with `~/`, the rest
     * single-quoted, a quote in it as `'\''`. Nothing is run: it is a paste, no Return.
     */
    @Test
    fun insertPathTypesAnOddlyNamedFileAsOneShellWord() {
        assumeTrue(onRobolectric)
        // The terminal pane is drawn by libghostty.
        assumeTrue("libghostty is not built for this computer", ghosttyLoads())
        val home = File(System.getProperty("user.home")).absoluteFile
        val root = File(home, "aaa-rexpocket-insert-${System.nanoTime()}").also { made = it }
        val folder = File(root, "it's here").apply { mkdirs() }
        File(folder, "my \$file.txt").writeText("x")
        val m = onTerminal()
        val block = m.terminalUi.value.pocket.view!!.focusedBlock()!!.id

        compose.onNodeWithContentDescription(string(R.string.action_more)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.insert_path)).performScrollTo().performClick()
        awaitFolder("~", root.name)
        entry(root.name).performScrollTo().performClick()
        // The heading names a folder as soon as it is asked for; its rows come with Rex's answer.
        awaitFolder("~/${root.name}", "it's here")
        entry("it's here").performScrollTo().performClick()
        awaitFolder("~/${root.name}/it's here", "my \$file.txt")
        compose.onNode(hasText(string(R.string.insert_path_up, "~/${root.name}")) and hasClickAction()).performScrollTo().performClick()
        awaitFolder("~/${root.name}", "it's here")
        entry("it's here").performScrollTo().performClick()
        awaitFolder("~/${root.name}/it's here", "my \$file.txt")
        entry("my \$file.txt").performScrollTo().performClick()
        compose.awaitThat { desk.rex.inputs.isNotEmpty() }
        assertEquals(listOf("paste $block ~/'${root.name}/it'\\''s here/my \$file.txt'"), desk.rex.inputs.toList())
    }
}
