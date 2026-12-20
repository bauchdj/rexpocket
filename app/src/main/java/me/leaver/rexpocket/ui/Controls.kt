package me.leaver.rexpocket.ui

import android.view.ViewConfiguration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.DoubleTapAction
import me.leaver.rexpocket.core.GestureSettings
import me.leaver.rexpocket.core.LongPressAction
import me.leaver.rexpocket.core.TapAction
import me.leaver.rexpocket.ui.guide.GuideSpot
import me.leaver.rexpocket.ui.guide.guideTarget
import kotlin.math.roundToInt

// Settings › Keyboard › Terminal controls: what a tap, a double tap and a long press on the pane do,
// and how long the two that wait for time take.

private enum class Timing { DoubleTap, LongPress }

/**
 * The rows of Terminal controls. The values are the app's own (the view model's, collected in
 * RexApp); a change goes out through [onGestures] and comes back as the new [gestures].
 */
@Composable
internal fun SheetScope.TerminalControls(gestures: GestureSettings, onGestures: (GestureSettings) -> Unit) {
    var timing by remember { mutableStateOf<Timing?>(null) }
    val systemDoubleTap = ViewConfiguration.getDoubleTapTimeout()
    val systemLongPress = ViewConfiguration.getLongPressTimeout()
    Group(stringResource(R.string.controls_group_gestures)) {
        // Each row opens a picker of its choices (Pickers.kt); the sheet stays open under it, so the
        // detail shows the change. The icon is the action chosen, not the gesture, so it changes
        // with it (choice(), below).
        ChoiceRow(stringResource(R.string.gesture_tap), TapAction.entries, gestures.tap, ::choice, modifier = Modifier.guideTarget(GuideSpot.GestureTap)) {
            onGestures(gestures.copy(tap = it))
        }
        ChoiceRow(stringResource(R.string.gesture_double_tap), DoubleTapAction.entries, gestures.doubleTap, ::choice) {
            onGestures(gestures.copy(doubleTap = it))
        }
        ChoiceRow(stringResource(R.string.gesture_long_press), LongPressAction.entries, gestures.longPress, ::choice) {
            onGestures(gestures.copy(longPress = it))
        }
        // The rest are about time: an hourglass for the wait, a timer for the two durations.
        ChoiceRow(
            label = stringResource(R.string.gesture_wait),
            options = ON_OFF,
            current = gestures.waitForDoubleTap,
            choice = ::waitChoice,
            icon = R.drawable.ic_hourglass,
        ) { onGestures(gestures.copy(waitForDoubleTap = it)) }
        SheetItem(
            label = stringResource(R.string.gesture_double_tap_time),
            icon = R.drawable.ic_timer,
            detail = msLabel(gestures.doubleTapMs, systemDoubleTap),
            keepOpen = true,
            opens = true,
        ) { timing = Timing.DoubleTap }
        SheetItem(
            label = stringResource(R.string.gesture_long_press_time),
            icon = R.drawable.ic_timer,
            detail = msLabel(gestures.longPressMs, systemLongPress),
            keepOpen = true,
            opens = true,
        ) { timing = Timing.LongPress }
    }
    when (timing) {
        Timing.DoubleTap -> TimingDialog(
            title = stringResource(R.string.gesture_double_tap_time),
            hint = stringResource(R.string.gesture_double_tap_time_hint),
            current = gestures.doubleTapMs,
            system = systemDoubleTap,
            range = GestureSettings.DOUBLE_TAP_RANGE,
            step = 25,
            onDismiss = { timing = null },
        ) { onGestures(gestures.copy(doubleTapMs = it)) }
        Timing.LongPress -> TimingDialog(
            title = stringResource(R.string.gesture_long_press_time),
            hint = stringResource(R.string.gesture_long_press_time_hint),
            current = gestures.longPressMs,
            system = systemLongPress,
            range = GestureSettings.LONG_PRESS_RANGE,
            step = 50,
            onDismiss = { timing = null },
        ) { onGestures(gestures.copy(longPressMs = it)) }
        null -> Unit
    }
}

@Composable
private fun msLabel(ms: Int, system: Int): String =
    if (ms <= 0) stringResource(R.string.gesture_time_system, system) else stringResource(R.string.gesture_time_ms, ms)

/*
 * What a choice row shows for its value, and its picker for each option: the words, the icon of the
 * action chosen and what it does ([Choice]). One function per setting, so a row's detail and its
 * icon come from the same place and cannot disagree. An action that does nothing has the neutral
 * "block" mark rather than no icon, so the group's labels keep their keyline.
 */

/** A setting that is on or off, in the order its picker lists them. */
internal val ON_OFF = listOf(true, false)

internal fun choice(action: TapAction): Choice = when (action) {
    TapAction.Keyboard -> Choice(R.string.gesture_open_keyboard, R.drawable.ic_keyboard, R.string.gesture_open_keyboard_hint)
    TapAction.Toggle -> Choice(R.string.gesture_toggle_keyboard, R.drawable.ic_keyboard, R.string.gesture_toggle_keyboard_hint)
    TapAction.Nothing -> Choice(R.string.gesture_nothing, R.drawable.ic_block, R.string.gesture_tap_nothing_hint)
}

internal fun choice(action: DoubleTapAction): Choice = when (action) {
    DoubleTapAction.FullScreen -> Choice(R.string.action_full_screen, R.drawable.ic_fullscreen, R.string.gesture_full_screen_hint)
    DoubleTapAction.Keyboard -> Choice(R.string.gesture_toggle_keyboard, R.drawable.ic_keyboard, R.string.gesture_toggle_keyboard_hint)
    DoubleTapAction.Nothing -> Choice(R.string.gesture_nothing, R.drawable.ic_block, R.string.gesture_double_tap_nothing_hint)
}

internal fun choice(action: LongPressAction): Choice = when (action) {
    LongPressAction.Select -> Choice(R.string.gesture_select, R.drawable.ic_text_select, R.string.gesture_select_hint)
    LongPressAction.FullScreen -> Choice(R.string.action_full_screen, R.drawable.ic_fullscreen, R.string.gesture_full_screen_hint)
    LongPressAction.Keyboard -> Choice(R.string.gesture_toggle_keyboard, R.drawable.ic_keyboard, R.string.gesture_toggle_keyboard_hint)
}

/** Wait for a double tap: an hourglass for the wait, a finger for a tap that acts at once. */
internal fun waitChoice(on: Boolean): Choice =
    if (on) Choice(R.string.gesture_on, R.drawable.ic_hourglass, R.string.gesture_wait_on)
    else Choice(R.string.gesture_off, R.drawable.ic_touch_app, R.string.gesture_wait_off)

/**
 * A time picked on a slider, the way a keyboard app sets its long press. Starts at the phone's own
 * time when none was chosen, and "Use the phone's" goes back to following it.
 */
@Composable
private fun TimingDialog(
    title: String,
    hint: String,
    current: Int,
    system: Int,
    range: IntRange,
    step: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    var value by remember { mutableFloatStateOf((if (current > 0) current else system).coerceIn(range).toFloat()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Colors.surface,
        title = { Text(title, color = Colors.ink) },
        text = {
            Column {
                Text(hint, color = Colors.muted, fontSize = TextStyles.label)
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.gesture_time_ms, value.roundToInt()), color = Colors.ink, fontSize = TextStyles.body)
                Slider(
                    value = value,
                    onValueChange = { value = (it / step).roundToInt() * step.toFloat() },
                    valueRange = range.first.toFloat()..range.last.toFloat(),
                    steps = (range.last - range.first) / step - 1,
                    colors = SliderDefaults.colors(thumbColor = Colors.accent, activeTrackColor = Colors.accent),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onPick(value.roundToInt())
                onDismiss()
            }) { Text(stringResource(R.string.action_save), color = Colors.accent) }
        },
        dismissButton = {
            TextButton(onClick = {
                onPick(0)
                onDismiss()
            }) { Text(stringResource(R.string.gesture_time_use_system), color = Colors.muted) }
        },
    )
}
