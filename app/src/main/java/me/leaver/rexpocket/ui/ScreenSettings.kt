package me.leaver.rexpocket.ui

import android.content.pm.ActivityInfo
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.CtrlCKey
import me.leaver.rexpocket.core.PaneEdge
import me.leaver.rexpocket.core.Rotation
import me.leaver.rexpocket.core.ScreenPrefs
import me.leaver.rexpocket.core.TopBarHide

// Settings › Screen: when the terminal's top bar steps aside, whether a full-screen program fits
// above the keyboard, the colour of the pane's edges, whether full screen keeps the key bar, and
// which way the app turns. Gestures (the double tap that turns full screen on, among them) are on
// Settings › Keyboard › Terminal controls. Each row has its one line under it; each
// picker says what every choice does. The values are the view model's (collected in RexApp); a
// change goes out through onScreen and comes back as the new ScreenPrefs.

/** The rows of Settings › Screen. */
@Composable
internal fun SheetScope.ScreenSettings(screen: ScreenPrefs, onScreen: (ScreenPrefs) -> Unit) {
    Group {
        ChoiceRow(stringResource(R.string.topbar_title), TopBarHide.entries, screen.topBarHide, ::choice, icon = R.drawable.ic_fullscreen) {
            onScreen(screen.copy(topBarHide = it))
        }
    }
    SettingNote(R.string.topbar_note)
    Group {
        ChoiceRow(stringResource(R.string.fullscreen_resize), ON_OFF, screen.resize, ::resizeChoice, icon = R.drawable.ic_keyboard_resize) {
            onScreen(screen.copy(resize = it))
        }
    }
    SettingNote(R.string.fullscreen_resize_note)
    Group {
        ChoiceRow(stringResource(R.string.pane_edge_title), PaneEdge.entries, screen.paneEdge, ::choice, icon = R.drawable.ic_palette) {
            onScreen(screen.copy(paneEdge = it))
        }
    }
    SettingNote(R.string.pane_edge_note)
    Group {
        ChoiceRow(stringResource(R.string.fullscreen_keybar), ON_OFF, screen.keyBarInFullScreen, ::fullScreenKeyBarChoice, icon = R.drawable.ic_fullscreen) {
            onScreen(screen.copy(keyBarInFullScreen = it))
        }
    }
    SettingNote(R.string.fullscreen_keybar_note)
    Group {
        ChoiceRow(stringResource(R.string.rotation_title), Rotation.entries, screen.rotation, ::choice, icon = R.drawable.ic_swap) {
            onScreen(screen.copy(rotation = it))
        }
    }
    SettingNote(R.string.rotation_note)
}

/** Holds the activity to the person's [rotation]; [Rotation.Phone] gives the choice back to the phone. */
@Composable
internal fun AppRotation(rotation: Rotation) {
    val activity = LocalContext.current.findActivity() ?: return
    LaunchedEffect(activity, rotation) {
        activity.requestedOrientation = rotation.orientation
    }
}

internal val Rotation.orientation: Int
    get() = when (this) {
        Rotation.Phone -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        Rotation.Portrait -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        Rotation.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

internal fun choice(rotation: Rotation): Choice = when (rotation) {
    Rotation.Phone -> Choice(R.string.rotation_phone, R.drawable.ic_swap, R.string.rotation_phone_hint)
    Rotation.Portrait -> Choice(R.string.rotation_portrait, R.drawable.ic_swap, R.string.rotation_portrait_hint)
    Rotation.Landscape -> Choice(R.string.rotation_landscape, R.drawable.ic_swap, R.string.rotation_landscape_hint)
}

internal fun fullScreenKeyBarChoice(on: Boolean): Choice =
    if (on) Choice(R.string.gesture_on, R.drawable.ic_keyboard, R.string.fullscreen_keybar_on_hint)
    else Choice(R.string.gesture_off, R.drawable.ic_fullscreen, R.string.fullscreen_keybar_off_hint)

/** Settings › Keyboard's row for the key-by-key rule, under Autocorrect, which it overrides. */
@Composable
internal fun SheetScope.KeyByKeyRow(screen: ScreenPrefs, onScreen: (ScreenPrefs) -> Unit) {
    Group {
        ChoiceRow(stringResource(R.string.fullscreen_keys), ON_OFF, screen.keyByKey, ::keyByKeyChoice, icon = R.drawable.ic_keyboard) {
            onScreen(screen.copy(keyByKey = it))
        }
    }
    SettingNote(R.string.fullscreen_keys_note)
}

/**
 * Settings › Keyboard's Reset to defaults, the old release's Terminal controls reset: after a
 * confirm, everything on the page and in Terminal controls as the app comes, through [onReset].
 * Arrange keys has its own Reset, so the keys and pills stay. Muted and off while [atDefaults].
 */
@Composable
internal fun SheetScope.KeyboardReset(atDefaults: Boolean, onReset: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Group(icons = false) {
        SheetItem(
            label = stringResource(R.string.controls_reset),
            color = if (atDefaults) Colors.muted else Colors.accent,
            enabled = !atDefaults,
            keepOpen = true,
            onClick = { confirm = true },
        )
    }
    SettingNote(R.string.controls_reset_body)
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Colors.surface,
            title = { Text(stringResource(R.string.controls_reset_title), color = Colors.ink) },
            text = { Text(stringResource(R.string.controls_reset_confirm_body), color = Colors.muted) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onReset()
                }) { Text(stringResource(R.string.notifications_reset_confirm), color = Colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.action_cancel), color = Colors.muted) }
            },
        )
    }
}

/** The one line under a settings row that says what it is for. */
@Composable
internal fun SettingNote(@StringRes text: Int) {
    Text(
        stringResource(text),
        color = Colors.muted,
        fontSize = TextStyles.label,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

internal fun choice(mode: TopBarHide): Choice = when (mode) {
    TopBarHide.Never -> Choice(R.string.topbar_never, R.drawable.ic_fullscreen_exit, R.string.topbar_never_hint)
    TopBarHide.Keyboard -> Choice(R.string.topbar_keyboard, R.drawable.ic_keyboard, R.string.topbar_keyboard_hint)
    TopBarHide.FullScreenPrograms -> Choice(R.string.topbar_programs, R.drawable.ic_fullscreen, R.string.topbar_programs_hint)
    TopBarHide.KeyboardInFullScreenPrograms -> Choice(R.string.topbar_keyboard_programs, R.drawable.ic_keyboard_resize, R.string.topbar_keyboard_programs_hint)
}

internal fun choice(key: CtrlCKey): Choice = when (key) {
    CtrlCKey.Hold -> Choice(R.string.keybar_ctrl_c_hold, R.drawable.ic_touch, R.string.keybar_ctrl_c_hold_hint)
    CtrlCKey.Tap, CtrlCKey.Hidden -> Choice(R.string.keybar_ctrl_c_tap, R.drawable.ic_touch_app, R.string.keybar_ctrl_c_tap_hint)
}

internal fun choice(edge: PaneEdge): Choice = when (edge) {
    PaneEdge.Program -> Choice(R.string.pane_edge_program, R.drawable.ic_palette, R.string.pane_edge_program_hint)
    PaneEdge.Terminal -> Choice(R.string.pane_edge_terminal, R.drawable.ic_palette, R.string.pane_edge_terminal_hint)
}

internal fun resizeChoice(on: Boolean): Choice =
    if (on) Choice(R.string.gesture_on, R.drawable.ic_keyboard_resize, R.string.fullscreen_resize_on_hint)
    else Choice(R.string.gesture_off, R.drawable.ic_keyboard, R.string.fullscreen_resize_off_hint)

internal fun keyByKeyChoice(on: Boolean): Choice =
    if (on) Choice(R.string.gesture_on, R.drawable.ic_keyboard, R.string.fullscreen_keys_on_hint)
    else Choice(R.string.gesture_off, R.drawable.ic_keyboard, R.string.fullscreen_keys_off_hint)
