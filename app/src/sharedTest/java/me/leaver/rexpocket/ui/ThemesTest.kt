package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import me.leaver.rexpocket.data.DesignMode
import me.leaver.rexpocket.data.HostStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings, Themes: a pick changes the app's design at once and is what the next start reads. */
@RunWith(AndroidJUnit4::class)
class ThemesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `picking a design from Settings is kept`() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = launchedModel(compose, app)
            compose.setContent { RexPocketApp(model) }
            assertEquals(DesignMode.System, model.designMode.value)

            compose.openSettings()
            compose.tapRow(compose.activity.getString(R.string.settings_themes))
            compose.tapRow(compose.activity.getString(R.string.design_dark))

            assertEquals(DesignMode.Dark, model.designMode.value)
            assertEquals(DesignMode.Dark, HostStore(app).designMode())
        }
    }
}
