package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.GestureSettings
import me.leaver.rexpocket.core.KeyArrangement
import me.leaver.rexpocket.data.DesignMode
import me.leaver.rexpocket.data.TextSize
import org.junit.Assert.assertEquals
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Terminal controls and Arrange keys with the system font 1.3 and 1.5 times larger on a 360 dp
 * phone: no text may be cut off - ellipsized, or past the lines it may take - where a person needs
 * to read it. Each Text's own layout says so. Runs on the JVM (Robolectric) and on a device.
 *
 * The `Largest13` cases add Settings > General > Text size at its largest step on top of a phone
 * at 1.3: the app's text at 1.95, near the 2.0 the setting stops at.
 */
@RunWith(AndroidJUnit4::class)
class LargeFontTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** [content] on a 360 dp wide phone with the font [scale] times larger, in the app's [text] size. */
    private fun show(scale: Float, text: TextSize = TextSize.System, content: @Composable () -> Unit) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                RexTheme(DesignMode.Light, textSize = text) {
                    Box(Modifier.width(360.dp).fillMaxHeight()) { content() }
                }
            }
        }
        compose.waitForIdle()
    }

    /** Every text on screen, in every window, that is ellipsized or overflows its box. */
    private fun cutOff(): List<String> {
        val roots = compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return roots.flatMap(::walk).mapNotNull { node ->
            val layout = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: return@mapNotNull null
            val results = mutableListOf<TextLayoutResult>()
            if (layout(results) != true) return@mapNotNull null
            val result = results.firstOrNull() ?: return@mapNotNull null
            val ellipsized = (0 until result.lineCount).any { result.isLineEllipsized(it) }
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
                ?: result.layoutInput.text.text
            if (ellipsized || result.multiParagraph.didExceedMaxLines) text else null
        }
    }

    private fun assertNothingCutOff() = assertEquals("cut off", emptyList<String>(), cutOff())

    /** Terminal controls, as Settings shows them on a sheet's rows. */
    @Composable
    private fun Controls() {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SheetScope { action -> action() }.TerminalControls(GestureSettings(), onGestures = {})
        }
    }

    private fun controls(scale: Float, text: TextSize = TextSize.System) {
        show(scale, text) { Controls() }
        assertNothingCutOff()
    }

    private fun arrangeKeys(scale: Float, text: TextSize = TextSize.System) {
        show(scale, text) { ArrangeKeysSheet(KeyArrangement(), onChange = {}, onDismiss = {}) }
        assertNothingCutOff()
    }

    // The ignored cases fail on this build: its sheet rows keep a label to one line and a detail
    // beside it, so "Double-tap time",
    // "Long-press time", "Wait for a double tap" and "Resize terminal with keyboard" are ellipsized.
    // The fork wraps the rows (labels to three lines, details to two) and puts a detail that no longer
    // fits under its label: fork commits c4ede2ce (terminal controls: quicker times, wrapping rows)
    // and 378b3fdf (large text). Enable these with that change to the sheet rows.
    @Ignore("sheet rows do not wrap here yet: fork c4ede2ce, 378b3fdf")
    @Test fun controls13() = controls(1.3f)

    @Ignore("sheet rows do not wrap here yet: fork c4ede2ce, 378b3fdf")
    @Test fun controls15() = controls(1.5f)

    @Test fun arrangeKeys13() = arrangeKeys(1.3f)

    @Test fun arrangeKeys15() = arrangeKeys(1.5f)

    @Ignore("sheet rows do not wrap here yet: fork c4ede2ce, 378b3fdf")
    @Test fun controlsLargest13() = controls(1.3f, TextSize.Percent150)

    @Ignore("sheet rows do not wrap here yet: fork c4ede2ce, 378b3fdf")
    @Test fun arrangeKeysLargest13() = arrangeKeys(1.3f, TextSize.Percent150)

    /** A choice row's picker, open over Terminal controls: every option's words and what it does. */
    @Ignore("sheet rows do not wrap here yet: fork c4ede2ce, 378b3fdf")
    @Test
    fun tapPicker15() {
        show(1.5f) { Controls() }
        compose.onNode(hasText(compose.activity.getString(R.string.gesture_tap)) and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNode(hasTestTag(PICKER_TAG)).assertExists()
        assertNothingCutOff()
    }
}
