package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureScreenRoboImage
import me.leaver.rexpocket.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment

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
            val model = desk.launch(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.openSettings()
            compose.tapRow(compose.activity.getString(R.string.settings_themes))
            captureScreenRoboImage("build/outputs/roborazzi/settings-themes.png")
        }
    }

    /** The first run, with no hosts: Rex named and its three routes. */
    private fun emptyHome(name: String) {
        val model = launchedModel(compose, freshApp())
        compose.setContent { RexPocketApp(model) }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    }

    /** Settings on a Rex, then the rows called [rows] tapped in turn, such as Keyboard > Terminal controls. */
    private fun settings(name: String, vararg rows: Int) {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            compose.setContent { RexPocketApp(model) }
            compose.openSettings()
            for (row in rows) compose.tapRow(compose.activity.getString(row))
            captureScreenRoboImage("build/outputs/roborazzi/$name.png")
        }
    }

    private fun controls(name: String) = settings(name, R.string.settings_keyboard, R.string.controls_title)

    private fun arrangeKeys(name: String) = settings(name, R.string.settings_keyboard, R.string.arrange_title)

    /**
     * A narrow phone (360 dp) with the system font made [scale] times larger: what has to wrap
     * rather than be cut off or run into its neighbour. See docs/design/testing.md.
     */
    private fun large(scale: Float) {
        RuntimeEnvironment.setQualifiers(NARROW_PHONE)
        RuntimeEnvironment.setFontScale(scale)
    }

    @Test fun emptyHomeLandscape() {
        RuntimeEnvironment.setQualifiers(PHONE_LANDSCAPE)
        emptyHome("empty-home-landscape")
    }

    @Test fun largeFont13EmptyHome() { large(1.3f); emptyHome("large-1.3-empty-home") }
    @Test fun largeFont15EmptyHome() { large(1.5f); emptyHome("large-1.5-empty-home") }
    @Test fun largeFont13Controls() { large(1.3f); controls("large-1.3-controls") }
    @Test fun largeFont15Controls() { large(1.5f); controls("large-1.5-controls") }
    @Test fun largeFont13ArrangeKeys() { large(1.3f); arrangeKeys("large-1.3-arrange-keys") }
    @Test fun largeFont15ArrangeKeys() { large(1.5f); arrangeKeys("large-1.5-arrange-keys") }
    @Test fun largeFont13Settings() { large(1.3f); settings("large-1.3-settings") }
    @Test fun largeFont15Settings() { large(1.5f); settings("large-1.5-settings") }
}

/** A Pixel 6 on its side, as the emulator in device-test turned. */
private const val PHONE_LANDSCAPE = "w915dp-h411dp-land-xxhdpi"

/** A narrow phone, 360 dp wide, for the large-font pictures. */
private const val NARROW_PHONE = "w360dp-h780dp-port-xxhdpi"
