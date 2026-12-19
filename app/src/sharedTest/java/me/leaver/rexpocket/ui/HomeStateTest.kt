package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the person set on the home screen is still there when the window is rebuilt under it: a
 * folded host after a rotation.
 *
 * The whole app on its real view model and store, connected to ScriptedRex. Runs on the JVM
 * (Robolectric) and on the emulator.
 */
@RunWith(AndroidJUnit4::class)
class HomeStateTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val desk = RexOnDesk()
    private var model: RexViewModel? = null

    private fun string(id: Int) = compose.activity.getString(id)

    private fun start(restoration: StateRestorationTester): RexViewModel {
        val app = freshApp()
        desk.saveFor(app)
        val m = launchedModel(compose, app)
        model = m
        restoration.setContent { RexPocketApp(m) }
        compose.awaitLive(m, desk.host.id, desk.ids[0])
        return m
    }

    @After
    fun stop() {
        model?.let { m -> compose.disconnectAll(m) }
        desk.close()
    }

    private fun header(): SemanticsNodeInteraction = compose.onNode(hasText(desk.host.label) and hasClickAction())

    private val folded get() = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(R.string.state_folded))

    @Test
    fun aFoldSurvivesARotation() {
        val restoration = StateRestorationTester(compose)
        start(restoration)
        header().performClick()
        compose.waitForIdle()
        header().assert(folded)
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        header().assert(folded)
    }
}
