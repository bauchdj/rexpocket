package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureScreenRoboImage
import me.leaver.rexpocket.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pictures of screens for a person to look at: build/outputs/roborazzi. Nothing is compared against
 * them; what the screens do is the screen tests' (EmptyHomeTest, ThemesTest, ...). Each shows the
 * app's own screen on its view model, as those do.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the home of a first run`() {
        val model = launchedModel(compose, freshApp())
        compose.setContent { RexPocketApp(model) }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/home-empty.png")
    }

    @Test
    fun `the settings themes page`() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = launchedModel(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.openSettings()
            compose.tapRow(compose.activity.getString(R.string.settings_themes))
            captureScreenRoboImage("build/outputs/roborazzi/settings-themes.png")
        }
    }
}
