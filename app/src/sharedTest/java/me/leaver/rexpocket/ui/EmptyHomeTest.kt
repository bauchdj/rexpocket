package me.leaver.rexpocket.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.leaver.rexpocket.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What the first run shows: no host is saved, and the home says how to get one. */
@RunWith(AndroidJUnit4::class)
class EmptyHomeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `a first run says there are no hosts and how to add one`() {
        val model = launchedModel(compose, freshApp())
        compose.setContent { RexPocketApp(model) }
        compose.onNodeWithText(compose.activity.getString(R.string.home_no_hosts)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.home_no_hosts_body)).assertIsDisplayed()
        compose.assertStaysHome(model, ms = 300)
    }
}
