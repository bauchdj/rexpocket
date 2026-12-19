package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The hosts start connecting once, as the activity restores the view model. The first composition
 * asks again, and a rotation or the process coming back on the same view model asks a third time:
 * none of them connects a host that is already connecting.
 */
@RunWith(AndroidJUnit4::class)
class RestoreOnceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun bootstraps(desk: RexOnDesk) = desk.rex.calls.count { it.startsWith("session.bootstrap") }

    @Test
    fun `restoring again connects nothing a second time`() {
        RexOnDesk().use { desk ->
            val app = freshApp()
            desk.saveFor(app)
            val model = desk.launch(compose, app)
            compose.awaitLive(model, desk.host.id, desk.ids.last())
            assertEquals(1, bootstraps(desk))

            compose.runOnUiThread { model.restore() }
            compose.runOnUiThread { model.restore() }
            Thread.sleep(300)
            compose.waitForIdle()
            assertEquals("connected once", 1, bootstraps(desk))
        }
    }
}
