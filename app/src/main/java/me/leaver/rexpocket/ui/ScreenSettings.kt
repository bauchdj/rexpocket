package me.leaver.rexpocket.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.PaneEdge
import me.leaver.rexpocket.core.ScreenPrefs
import me.leaver.rexpocket.core.TopBarHide

// Settings › Screen: when the terminal's top bar steps aside, whether a full-screen program fits
// above the keyboard, and the colour of the pane's edges. Each row has its one line under it; each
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
}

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
