package me.leaver.rexpocket.ui

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import me.leaver.rexpocket.R

// What the settings screen tests drive: the app's own Settings sheet, opened from the home as a tap
// on its button does (the button is there once a host is saved), on the app's own view model and
// store, so that what a row shows and what it stores are the real ones.

/** Opens Settings from the home. */
internal fun AppRule.openSettings() {
    onNodeWithContentDescription(activity.getString(R.string.settings)).performClick()
    waitForIdle()
}

/** The sheet row labelled [label]. */
internal fun AppRule.row(label: String): SemanticsNodeInteraction =
    onNode(hasText(label) and hasClickAction())

/** Taps the sheet row labelled [label], which opens its page or does what it says. */
internal fun AppRule.tapRow(label: String) {
    row(label).performClick()
    waitForIdle()
}
