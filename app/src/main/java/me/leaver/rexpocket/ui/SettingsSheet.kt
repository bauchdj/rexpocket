package me.leaver.rexpocket.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import me.leaver.rexpocket.BuildConfig
import me.leaver.rexpocket.R
import me.leaver.rexpocket.alerts.Alerts
import me.leaver.rexpocket.alerts.BackgroundChecks
import me.leaver.rexpocket.core.AlertKind
import me.leaver.rexpocket.core.AlertPrefs
import me.leaver.rexpocket.core.BackgroundHosts
import me.leaver.rexpocket.core.BackgroundKeep
import me.leaver.rexpocket.core.GestureSettings
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.SecurityPrefs
import me.leaver.rexpocket.core.TailnetPolicy
import me.leaver.rexpocket.core.TailnetStage
import me.leaver.rexpocket.core.TailnetUse
import me.leaver.rexpocket.core.QuickReplies
import me.leaver.rexpocket.core.TailscaleMode
import me.leaver.rexpocket.core.TerminalColors
import me.leaver.rexpocket.core.UpdateChannel
import me.leaver.rexpocket.core.CtrlCKey
import me.leaver.rexpocket.core.KeyBarMode
import me.leaver.rexpocket.core.ScreenPrefs
import me.leaver.rexpocket.data.ClipboardReadPolicy
import me.leaver.rexpocket.data.DesignMode
import me.leaver.rexpocket.data.SavedHost
import me.leaver.rexpocket.data.TailscaleSettings
import me.leaver.rexpocket.data.TerminalThemePreset
import me.leaver.rexpocket.data.TextSize
import me.leaver.rexpocket.update.UpdateState
import me.leaver.rexpocket.ui.guide.ALL_GUIDE_PLACES
import me.leaver.rexpocket.ui.guide.GuideOpens
import me.leaver.rexpocket.ui.guide.GuideSpot
import me.leaver.rexpocket.ui.guide.LocalGuide
import me.leaver.rexpocket.ui.guide.guideTarget
import me.leaver.rexpocket.ui.guide.settingsPage
import kotlin.math.roundToInt

/** Where the credit for the interface goes; the README carries the long version. */
private const val SOURCE_URL = "https://github.com/leizhiyuan/rexpocket"

/** The pages of Settings; Help's entries say which one their control is on ([GuidePlace.settingsPage]). */
internal enum class SettingsPage {
    Root,
    General,
    RemoteHosts,
    Notifications,
    Background,
    Themes,
    Terminal,
    Keyboard,
    Screen,
    Security,
    Controls,
    About,
    QuickReplies,
}

@Composable
internal fun SettingsSheet(
    hosts: List<SavedHost>,
    hostStates: Map<String, PocketState>,
    onAddHost: () -> Unit,
    onImportHosts: () -> Unit,
    onBackup: () -> Unit,
    onEditHost: (SavedHost) -> Unit,
    tailscale: TailscaleSettings,
    /** Where the built-in node is on its way to the network; see [TailnetStage]. */
    tailnetStage: TailnetStage,
    onDismiss: () -> Unit,
    onTailscale: () -> Unit,
    /** Opens the tailnet's details: the node and its devices. */
    onTailnetDetails: () -> Unit,
    alerts: Boolean,
    onAlerts: () -> Unit,
    alertOnFinished: Boolean,
    onAlertOnFinished: (Boolean) -> Unit,
    alertPrefs: AlertPrefs,
    onAlertPrefs: (AlertPrefs) -> Unit,
    batteryUnrestricted: Boolean,
    onBatteryOptimization: () -> Unit,
    /** When Android last stopped background mode and could not start it again, or null. */
    androidStop: Long?,
    background: BackgroundHosts,
    onBackground: (hostId: String, keep: BackgroundKeep) -> Unit,
    /** How the joined tailnet is kept: while open or when needed, the linger, away, and its alerts. */
    tailnetUsage: TailnetUsage,
    onTailnetPolicy: (TailnetPolicy) -> Unit,
    designMode: DesignMode,
    onDesignMode: (DesignMode) -> Unit,
    terminalThemePreset: TerminalThemePreset,
    onTerminalThemePreset: (TerminalThemePreset) -> Unit,
    terminalColors: TerminalColors,
    onTerminalColors: (TerminalColors) -> Unit,
    textSize: TextSize,
    onTextSize: (TextSize) -> Unit,
    fontScale: Float,
    onFontScale: (Float) -> Unit,
    voiceTyping: Boolean,
    onVoiceTyping: (Boolean) -> Unit,
    autocorrect: Boolean,
    onAutocorrect: (Boolean) -> Unit,
    /** The terminal screen's choices (Settings › Screen, and the key-by-key row on Keyboard). */
    screenPrefs: ScreenPrefs,
    onScreenPrefs: (ScreenPrefs) -> Unit,
    /** Settings › General › Reopen the last tab on launch. */
    reopenLastTab: Boolean,
    onReopenLastTab: (Boolean) -> Unit,
    gestures: GestureSettings,
    onGestures: (GestureSettings) -> Unit,
    keyBarCtrlC: CtrlCKey,
    onKeyBarCtrlC: (CtrlCKey) -> Unit,
    /** When the key bar is drawn: always, the default; only with the screen keyboard; or never. */
    keyBarMode: KeyBarMode,
    onKeyBarMode: (KeyBarMode) -> Unit,
    /** True when a keyboard on the desk hides the key bar, the default. */
    keyBarDeskHides: Boolean,
    onKeyBarDeskHides: (Boolean) -> Unit,
    onFontSettings: () -> Unit,
    onArrangeKeys: () -> Unit,
    clipboardReadPolicy: ClipboardReadPolicy,
    onClipboardReadPolicy: (ClipboardReadPolicy) -> Unit,
    recording: Boolean,
    onDiagnostics: () -> Unit,
    update: UpdateState,
    onUpdate: () -> Unit,
    channel: UpdateChannel,
    onChannel: (UpdateChannel) -> Unit,
    security: SecurityPrefs,
    onSecurity: (SecurityPrefs) -> Unit,
    authenticate: Authenticate,
    /** Why the app lock cannot be turned on now, in words for the person; null when it can. Asked at each tap. */
    lockProblem: () -> String?,
    quickReplies: QuickReplies,
    onQuickReplies: (QuickReplies) -> Unit,
    /** Opens on Terminal › Quick replies, where the composer and the command palette send the person. */
    startOnQuickReplies: Boolean = false,
    /** True when a Quick Settings tile asked for the Background and notifications page. */
    showNotifications: Boolean,
    onNotificationsShown: () -> Unit,
    /** The page to open on: the first, unless Help is taking the person to a control on another. */
    initialPage: SettingsPage = SettingsPage.Root,
    /** The page shown, each time it changes: where Settings comes back to after a screen it opened. */
    onPage: (SettingsPage) -> Unit = {},
) {
    val context = LocalContext.current
    // The page and the search survive a recreation with Settings itself (RexApp keeps it open).
    var page by rememberSaveable { mutableStateOf(if (startOnQuickReplies) SettingsPage.QuickReplies else initialPage) }
    SideEffect { onPage(page) }
    var search by rememberSaveable { mutableStateOf("") }
    // Help took the person to a page of Settings while it was open.
    GuideOpens(ALL_GUIDE_PLACES) { asked ->
        asked.place.settingsPage()?.let {
            page = it
            search = ""
        }
    }
    // What the last tap on Lock RexPocket could not do, said under the row until the next one.
    var lockSaid by remember { mutableStateOf<String?>(null) }
    val firstLockProblem = remember { lockProblem() }
    fun say(text: String) {
        lockSaid = text
        toast(context, text)
    }
    // Turning the lock on asks the phone first, so a person who cannot answer it is never locked
    // out; a tap that cannot go ahead says why.
    fun toggleLock() {
        if (security.lock) {
            lockSaid = null
            onSecurity(security.copy(lock = false))
            return
        }
        val why = lockProblem()
        if (why != null) return say(why)
        authenticate.ask { result ->
            when (result) {
                AuthResult.Confirmed -> {
                    lockSaid = null
                    onSecurity(security.copy(lock = true))
                }
                AuthResult.Cancelled -> say(context.getString(R.string.security_lock_not_confirmed))
                is AuthResult.Failed -> say(context.getString(R.string.security_lock_failed, result.reason))
            }
        }
    }
    var confirmReset by remember { mutableStateOf(false) }
    // The quick reply the editor is open on, so Back closes it before it leaves the page.
    var replyEditing by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(showNotifications) {
        if (showNotifications) {
            page = SettingsPage.Notifications
            search = ""
            onNotificationsShown()
        }
    }

    // Back goes up a level: an open editor to its list, the list to Terminal, Terminal controls to
    // Keyboard (it opens from there), a page to the root, a search to the plain root; from there
    // it closes Settings. The sheet hears Back itself (ActionSheet), so this is its onBack.
    fun goBack() {
        when {
            page == SettingsPage.QuickReplies && replyEditing != null -> replyEditing = null
            page == SettingsPage.QuickReplies -> page = SettingsPage.Terminal
            page == SettingsPage.Controls -> page = SettingsPage.Keyboard
            page != SettingsPage.Root -> page = SettingsPage.Root
            else -> search = ""
        }
    }
    val back = if (page != SettingsPage.Root || search.isNotEmpty()) ::goBack else null

    val builtIn = tailscale.mode == TailscaleMode.BuiltIn
    val tailscaleDetail = when {
        !builtIn -> stringResource(R.string.tailscale_mode_external)
        tailnetStage is TailnetStage.Off -> stringResource(R.string.tailscale_not_joined)
        tailnetStage is TailnetStage.Connected -> stringResource(R.string.tailscale_state_running)
        else -> tailnetStageText(tailnetStage, tailscale.backend)
    }
    val switchedToStable = stringResource(R.string.update_channel_switched_stable)
    val switchedToPreview = stringResource(R.string.update_channel_switched_preview)
    val themeDetail =
        if (terminalThemePreset == TerminalThemePreset.Auto) stringResource(designMode.label)
        else stringResource(terminalThemePreset.label)

    val pageTitle = when (page) {
        SettingsPage.Root -> stringResource(R.string.settings)
        SettingsPage.General -> stringResource(R.string.settings_group_general)
        SettingsPage.RemoteHosts -> stringResource(R.string.settings_remote_hosts)
        SettingsPage.Notifications -> stringResource(R.string.notifications_title)
        SettingsPage.Background -> stringResource(R.string.bg_title)
        SettingsPage.Themes -> stringResource(R.string.settings_themes)
        SettingsPage.Terminal -> stringResource(R.string.settings_group_terminal)
        SettingsPage.Keyboard -> stringResource(R.string.settings_keyboard)
        SettingsPage.Screen -> stringResource(R.string.settings_screen)
        SettingsPage.Security -> stringResource(R.string.security_title)
        SettingsPage.Controls -> stringResource(R.string.controls_title)
        SettingsPage.About -> stringResource(R.string.settings_group_about)
        SettingsPage.QuickReplies -> stringResource(R.string.quick_replies_title)
    }

    ActionSheet(onDismiss = onDismiss, onBack = back) {
        // Header row with back arrow (subpages), centered title, and circular close button
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 4.dp),
        ) {
            if (page != SettingsPage.Root) {
                RoundButton(
                    R.drawable.ic_back,
                    stringResource(R.string.action_back),
                    ::goBack,
                    plate = Colors.key,
                    size = 38.dp,
                    iconSize = 20.dp,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
            Text(
                pageTitle,
                color = Colors.ink,
                fontSize = TextStyles.title,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center),
            )
            RoundButton(
                R.drawable.ic_close,
                stringResource(R.string.action_close),
                { close {} },
                plate = Colors.key,
                size = 38.dp,
                iconSize = 20.dp,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }

        val query = search.trim().lowercase()
        if (page == SettingsPage.Root && query.isNotEmpty()) {
            // Instant filtered search results across all settings
            val matches = buildList<@Composable SheetScope.() -> Unit> {
                val tailscaleLabel = tailnetTitle(tailscale.mode, tailscale.backend)
                if (tailscaleLabel.lowercase().contains(query)) {
                    add {
                        SheetItem(tailscaleLabel, icon = R.drawable.ic_tailnet, detail = tailscaleDetail, opens = true, onClick = onTailscale)
                    }
                }
                val notificationsLabel = stringResource(R.string.notifications_title)
                if (notificationsLabel.lowercase().contains(query)) {
                    add {
                        CategoryNavRow(
                            label = notificationsLabel,
                            icon = R.drawable.ic_notifications,
                            detail = stringResource(if (alerts) R.string.alerts_on else R.string.alerts_off),
                            onClick = { page = SettingsPage.Notifications; search = "" },
                        )
                    }
                }
                val alertsLabel = stringResource(R.string.alerts_title)
                if (alertsLabel.lowercase().contains(query)) {
                    add {
                        SheetItem(
                            alertsLabel,
                            icon = R.drawable.ic_notifications,
                            detail = stringResource(if (alerts) R.string.alerts_on else R.string.alerts_off),
                            keepOpen = true,
                            onClick = onAlerts,
                        )
                    }
                }
                val alertOnFinishedLabel = stringResource(R.string.alerts_on_finished_title)
                if (alerts && alertOnFinishedLabel.lowercase().contains(query)) {
                    add {
                        SheetItem(
                            alertOnFinishedLabel,
                            icon = R.drawable.ic_check,
                            detail = stringResource(if (alertOnFinished) R.string.alerts_on else R.string.alerts_off),
                            keepOpen = true,
                            onClick = { onAlertOnFinished(!alertOnFinished) },
                        )
                    }
                }
                val batteryLabel = stringResource(R.string.alerts_battery_title)
                if (alerts && batteryLabel.lowercase().contains(query)) {
                    add {
                        SheetItem(
                            batteryLabel,
                            icon = R.drawable.ic_bolt,
                            detail = stringResource(
                                if (batteryUnrestricted) R.string.alerts_battery_unrestricted else R.string.alerts_battery_restricted,
                            ),
                            keepOpen = true,
                            onClick = onBatteryOptimization,
                        )
                    }
                }
                val themesLabel = stringResource(R.string.settings_themes)
                if (themesLabel.lowercase().contains(query)) {
                    add {
                        CategoryNavRow(
                            label = themesLabel,
                            icon = R.drawable.ic_palette,
                            detail = themeDetail,
                            onClick = { page = SettingsPage.Themes; search = "" },
                        )
                    }
                }
                val textSizeLabel = stringResource(R.string.settings_text_size)
                if (textSizeLabel.lowercase().contains(query)) {
                    add {
                        CategoryNavRow(
                            label = textSizeLabel,
                            icon = R.drawable.ic_palette,
                            detail = textSize.label(),
                            onClick = { page = SettingsPage.Themes; search = "" },
                        )
                    }
                }
                val terminalColorsLabel = stringResource(R.string.appearance_terminal)
                if (terminalColorsLabel.lowercase().contains(query)) {
                    add {
                        CategoryNavRow(
                            label = terminalColorsLabel,
                            icon = R.drawable.ic_palette,
                            detail = stringResource(terminalColors.label),
                            onClick = { page = SettingsPage.Themes; search = "" },
                        )
                    }
                }
                val fontLabel = stringResource(R.string.terminal_font_title)
                if (fontLabel.lowercase().contains(query)) {
                    add { SheetItem(fontLabel, icon = R.drawable.ic_settings, opens = true, onClick = onFontSettings) }
                }
                val clipboardReadLabel = stringResource(R.string.clipboard_read_title)
                if (clipboardReadLabel.lowercase().contains(query)) {
                    add {
                        CategoryNavRow(
                            label = clipboardReadLabel,
                            icon = R.drawable.ic_paste,
                            detail = stringResource(clipboardReadPolicy.label),
                            onClick = { page = SettingsPage.Terminal; search = "" },
                        )
                    }
                }
                val quickRepliesLabel = stringResource(R.string.quick_replies_title)
                if (quickRepliesLabel.lowercase().contains(query)) {
                    add {
                        CategoryNavRow(
                            label = quickRepliesLabel,
                            icon = R.drawable.ic_return,
                            detail = quickRepliesDetail(quickReplies),
                            onClick = { page = SettingsPage.QuickReplies; search = "" },
                        )
                    }
                }
                val voiceLabel = stringResource(R.string.voice_typing)
                if (matchesVoiceTypingSearch(query, voiceLabel)) {
                    add {
                        CategoryNavRow(
                            label = voiceLabel,
                            icon = R.drawable.ic_keyboard,
                            detail = stringResource(if (voiceTyping) R.string.filter_on else R.string.filter_off),
                            onClick = { page = SettingsPage.Keyboard; search = "" },
                        )
                    }
                }
                val autocorrectLabel = stringResource(R.string.autocorrect)
                if (matchesAutocorrectSearch(query, autocorrectLabel)) {
                    add {
                        CategoryNavRow(
                            label = autocorrectLabel,
                            icon = R.drawable.ic_keyboard,
                            detail = stringResource(if (autocorrect) R.string.filter_on else R.string.filter_off),
                            onClick = { page = SettingsPage.Keyboard; search = "" },
                        )
                    }
                }
                val controlsLabel = stringResource(R.string.controls_title)
                if (matchesControlsSearch(query, controlsLabel)) {
                    add {
                        CategoryNavRow(
                            label = controlsLabel,
                            icon = R.drawable.ic_touch,
                            onClick = { page = SettingsPage.Controls; search = "" },
                        )
                    }
                }
                val screenLabels = listOf(
                    stringResource(R.string.settings_screen),
                    stringResource(R.string.topbar_title),
                    stringResource(R.string.fullscreen_resize),
                    stringResource(R.string.pane_edge_title),
                    stringResource(R.string.fullscreen_keybar),
                    stringResource(R.string.rotation_title),
                )
                if (screenLabels.any { it.lowercase().contains(query) }) {
                    add {
                        CategoryNavRow(
                            label = screenLabels.first(),
                            icon = R.drawable.ic_fullscreen,
                            detail = stringResource(choice(screenPrefs.topBarHide).label),
                            onClick = { page = SettingsPage.Screen; search = "" },
                        )
                    }
                }
                val keyByKeyLabel = stringResource(R.string.fullscreen_keys)
                if (keyByKeyLabel.lowercase().contains(query)) {
                    add {
                        CategoryNavRow(
                            label = keyByKeyLabel,
                            icon = R.drawable.ic_keyboard,
                            detail = stringResource(if (screenPrefs.keyByKey) R.string.filter_on else R.string.filter_off),
                            onClick = { page = SettingsPage.Keyboard; search = "" },
                        )
                    }
                }
                val keyBarLabel = stringResource(R.string.keybar_title)
                if (keyBarLabel.lowercase().contains(query)) {
                    add {
                        CategoryNavRow(
                            label = keyBarLabel,
                            icon = R.drawable.ic_keyboard,
                            detail = stringResource(keyBarMode.label),
                            onClick = { page = SettingsPage.Keyboard; search = "" },
                        )
                    }
                }
                val securityLabel = stringResource(R.string.security_title)
                val lockLabel = stringResource(R.string.security_lock)
                val screenshotsLabel = stringResource(R.string.security_block_screenshots)
                if (listOf(securityLabel, lockLabel, screenshotsLabel).any { it.lowercase().contains(query) }) {
                    add {
                        CategoryNavRow(
                            label = securityLabel,
                            icon = R.drawable.ic_lock,
                            detail = securityDetail(security),
                            onClick = { page = SettingsPage.Security; search = "" },
                        )
                    }
                }
                val arrangeLabel = stringResource(R.string.arrange_title)
                if (arrangeLabel.lowercase().contains(query)) {
                    add { SheetItem(arrangeLabel, icon = R.drawable.ic_keyboard, opens = true, onClick = onArrangeKeys) }
                }
                val diagLabel = stringResource(R.string.diagnostics)
                if (diagLabel.lowercase().contains(query)) {
                    add {
                        SheetItem(
                            diagLabel,
                            icon = R.drawable.ic_bug_report,
                            detail = stringResource(if (recording) R.string.diagnostics_state_on else R.string.diagnostics_state_off),
                            opens = true,
                            onClick = onDiagnostics,
                        )
                    }
                }
                val hostsLabel = stringResource(R.string.settings_remote_hosts)
                if (hostsLabel.lowercase().contains(query)) {
                    add {
                        CategoryNavRow(
                            label = hostsLabel,
                            icon = R.drawable.ic_host,
                            count = hosts.size,
                            onClick = { page = SettingsPage.RemoteHosts; search = "" },
                        )
                    }
                }
                val backupLabel = stringResource(R.string.backup_title)
                val backupGroupLabel = stringResource(R.string.settings_group_backup)
                if (backupLabel.lowercase().contains(query) || backupGroupLabel.lowercase().contains(query)) {
                    add { SheetItem(backupLabel, icon = R.drawable.ic_lock, onClick = onBackup) }
                }
            }
            if (matches.isEmpty()) {
                Text(
                    stringResource(R.string.search_none),
                    color = Colors.muted,
                    fontSize = TextStyles.subhead,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                )
            } else {
                Group { matches.forEach { it() } }
            }
        } else {
            when (page) {
                SettingsPage.Root -> {
                    Group {
                        CategoryNavRow(
                            label = stringResource(R.string.settings_group_general),
                            icon = R.drawable.ic_settings,
                            onClick = { page = SettingsPage.General },
                        )
                        CategoryNavRow(
                            label = stringResource(R.string.settings_remote_hosts),
                            icon = R.drawable.ic_host,
                            count = hosts.size,
                            onClick = { page = SettingsPage.RemoteHosts },
                        )
                        CategoryNavRow(
                            label = stringResource(R.string.notifications_title),
                            icon = R.drawable.ic_notifications,
                            detail = stringResource(if (alerts) R.string.alerts_on else R.string.alerts_off),
                            onClick = { page = SettingsPage.Notifications },
                        )
                        CategoryNavRow(
                            label = stringResource(R.string.security_title),
                            icon = R.drawable.ic_lock,
                            detail = securityDetail(security),
                            onClick = { page = SettingsPage.Security },
                        )
                    }
                    Group {
                        CategoryNavRow(
                            label = stringResource(R.string.settings_themes),
                            modifier = Modifier.guideTarget(GuideSpot.SetThemes),
                            icon = R.drawable.ic_palette,
                            detail = themeDetail,
                            onClick = { page = SettingsPage.Themes },
                        )
                    }
                    Group {
                        CategoryNavRow(
                            label = stringResource(R.string.settings_group_terminal),
                            icon = R.drawable.ic_sessions,
                            onClick = { page = SettingsPage.Terminal },
                        )
                        CategoryNavRow(
                            label = stringResource(R.string.settings_keyboard),
                            icon = R.drawable.ic_keyboard,
                            onClick = { page = SettingsPage.Keyboard },
                        )
                        CategoryNavRow(
                            label = stringResource(R.string.settings_screen),
                            icon = R.drawable.ic_fullscreen,
                            detail = stringResource(choice(screenPrefs.topBarHide).label),
                            onClick = { page = SettingsPage.Screen },
                        )
                    }
                    Group {
                        CategoryNavRow(
                            label = stringResource(R.string.settings_developer),
                            modifier = Modifier.guideTarget(GuideSpot.SetDiagnostics),
                            icon = R.drawable.ic_bug_report,
                            detail = stringResource(if (recording) R.string.diagnostics_state_on else R.string.diagnostics_state_off),
                            onClick = onDiagnostics,
                        )
                    }
                    LocalGuide.current?.let { guide ->
                        Group {
                            CategoryNavRow(
                                label = stringResource(R.string.guide_menu),
                                icon = R.drawable.ic_help,
                                modifier = Modifier.guideTarget(GuideSpot.SetHelp),
                                onClick = { close { guide.openHelp() } },
                            )
                        }
                    }
                    Group {
                        CategoryNavRow(
                            label = stringResource(R.string.settings_group_about),
                            icon = R.drawable.ic_info,
                            detail = BuildConfig.VERSION_NAME,
                            onClick = { page = SettingsPage.About },
                        )
                    }
                }

                SettingsPage.General -> {
                    Group(stringResource(R.string.settings_group_connection)) {
                        SheetItem(
                            label = tailnetTitle(tailscale.mode, tailscale.backend),
                            modifier = Modifier.guideTarget(GuideSpot.SetTailnet),
                            icon = R.drawable.ic_tailnet,
                            detail = tailscaleDetail,
                            opens = true,
                            onClick = onTailscale,
                        )
                        if (builtIn && tailnetStage is TailnetStage.Connected) {
                            SheetItem(
                                label = stringResource(R.string.action_devices),
                                icon = R.drawable.ic_host,
                                opens = true,
                                onClick = onTailnetDetails,
                            )
                        }
                        if (hosts.isNotEmpty() || (builtIn && tailscale.enabled)) {
                            SheetItem(
                                label = stringResource(R.string.bg_title),
                                icon = R.drawable.ic_host,
                                onClick = { page = SettingsPage.Background },
                            )
                        }
                    }
                    Group {
                        SheetItem(
                            label = stringResource(R.string.reopen_last_tab),
                            icon = R.drawable.ic_restart,
                            detail = stringResource(if (reopenLastTab) R.string.filter_on else R.string.filter_off),
                            supporting = stringResource(if (reopenLastTab) R.string.reopen_last_tab_on else R.string.reopen_last_tab_off),
                            keepOpen = true,
                            onClick = { onReopenLastTab(!reopenLastTab) },
                        )
                    }
                    Group(stringResource(R.string.settings_group_backup)) {
                        SheetItem(
                            label = stringResource(R.string.backup_title),
                            icon = R.drawable.ic_lock,
                            onClick = onBackup,
                        )
                    }
                }

                SettingsPage.RemoteHosts -> {
                    if (hosts.isNotEmpty()) {
                        Group(stringResource(R.string.settings_remote_hosts)) {
                            hosts.forEach { host ->
                                val st = hostStates[host.id]
                                SheetItem(
                                    label = host.label,
                                    icon = R.drawable.ic_host,
                                    detail = if (st == null) stringResource(R.string.host_not_connected) else phaseText(st),
                                    onClick = { onEditHost(host) },
                                )
                            }
                        }
                    }
                    Group {
                        SheetItem(
                            label = stringResource(R.string.action_add_host),
                            color = Colors.accent,
                            icon = R.drawable.ic_add,
                            onClick = onAddHost,
                        )
                        SheetItem(
                            label = stringResource(R.string.import_hosts_title),
                            color = Colors.accent,
                            icon = R.drawable.ic_host,
                            onClick = onImportHosts,
                        )
                    }
                }

                SettingsPage.Notifications -> {
                    // Read again whenever the app comes back: the person may have changed them in Android's settings.
                    var resumed by remember { mutableIntStateOf(0) }
                    LifecycleResumeEffect(Unit) {
                        resumed++
                        onPauseOrDispose { }
                    }
                    val checks = remember(resumed, alerts) { BackgroundChecks.read(context) }
                    val blocked = remember(resumed) { AlertKind.entries.associateWith { Alerts.channelBlocked(context, it) } }
                    val progressOff = remember(resumed) { Alerts.channelOff(context, Alerts.CHANNEL_PROGRESS) }
                    val on = stringResource(R.string.alerts_on)
                    val off = stringResource(R.string.alerts_off)
                    val fix = stringResource(R.string.bg_fix)
                    Group {
                        SheetItem(
                            label = stringResource(R.string.alerts_title),
                            modifier = Modifier.guideTarget(GuideSpot.AlertsSwitch),
                            icon = R.drawable.ic_notifications,
                            detail = if (alerts) on else off,
                            keepOpen = true,
                            onClick = onAlerts,
                        )
                        if (alerts) {
                            SheetItem(
                                label = stringResource(R.string.alerts_on_finished_title),
                                icon = R.drawable.ic_check,
                                detail = if (alertOnFinished) on else off,
                                keepOpen = true,
                                onClick = { onAlertOnFinished(!alertOnFinished) },
                            )
                        }
                        if (androidStop != null) {
                            SheetItem(
                                label = stringResource(R.string.bg_android_stopped),
                                icon = R.drawable.ic_bolt,
                                detail = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                                    .format(java.util.Date(androidStop)),
                                color = Colors.danger,
                                keepOpen = true,
                                onClick = onBatteryOptimization,
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.notifications_background_body),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    if (androidStop != null) {
                        Text(
                            stringResource(
                                R.string.bg_android_stopped_body,
                                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                                    .format(java.util.Date(androidStop)),
                            ),
                            color = Colors.muted,
                            fontSize = TextStyles.label,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    // What to be told about comes first: the checks below are set once, these are what
                    // people come here to change. Each switch stays usable with alerts off; the choice is
                    // kept for when they come on.
                    Group(stringResource(R.string.notifications_group_when), icons = false) {
                        for (kind in ALERT_SWITCHES) {
                            val value = kind.get(alertPrefs)
                            SheetItem(
                                label = stringResource(kind.label),
                                detail = if (value) on else off,
                                keepOpen = true,
                                onClick = { onAlertPrefs(kind.set(alertPrefs, !value)) },
                            )
                        }
                    }
                    Group(stringResource(R.string.notifications_group_screen), icons = false) {
                        SheetItem(
                            label = stringResource(R.string.notifications_vibrate),
                            detail = if (alertPrefs.vibrate) on else off,
                            keepOpen = true,
                            onClick = { onAlertPrefs(alertPrefs.copy(vibrate = !alertPrefs.vibrate)) },
                        )
                    }
                    // A program's progress bar as a notification of its own while away: off by default, as it
                    // is a notification that stays while the work goes on.
                    Group(stringResource(R.string.notifications_group_progress), icons = false) {
                        SheetItem(
                            label = stringResource(R.string.notifications_progress),
                            supporting = stringResource(R.string.notifications_progress_body),
                            detail = if (alertPrefs.progress) on else off,
                            keepOpen = true,
                            onClick = { onAlertPrefs(alertPrefs.copy(progress = !alertPrefs.progress)) },
                        )
                    }
                    // What Android lets background mode do, and a Fix for each that is not as it should be.
                    Group(stringResource(R.string.bg_group_checks)) {
                        // The background-mode notification: only with background mode on, and hidden when
                        // Android hides it; the service still runs then, without its Stop and host buttons.
                        val watch = watchCheck(alerts, checks)
                        SheetItem(
                            label = stringResource(R.string.bg_watch_check),
                            icon = R.drawable.ic_notifications,
                            supporting = when (watch) {
                                WatchCheck.ModeOff -> stringResource(R.string.bg_watch_check_off)
                                WatchCheck.Hidden -> stringResource(R.string.bg_watch_check_hidden)
                                WatchCheck.Shown -> stringResource(R.string.bg_watch_check_shown)
                            },
                            detail = when (watch) {
                                WatchCheck.ModeOff -> stringResource(R.string.bg_turn_on_short)
                                WatchCheck.Hidden -> fix
                                WatchCheck.Shown -> stringResource(R.string.notifications_allowed)
                            },
                            keepOpen = true,
                            opens = watch == WatchCheck.Hidden,
                            modifier = Modifier.testTag(WATCH_CHECK_TAG),
                            onClick = {
                                if (watch == WatchCheck.ModeOff) onAlerts() else context.startActivity(Alerts.watchSettings(context))
                            },
                        )
                        SheetItem(
                            label = stringResource(R.string.notifications_android),
                            icon = R.drawable.ic_notifications,
                            detail = if (checks.notifications) stringResource(R.string.notifications_allowed) else fix,
                            keepOpen = true,
                            onClick = { context.startActivity(Alerts.systemSettings(context)) },
                        )
                        SheetItem(
                            label = stringResource(R.string.alerts_battery_title),
                            icon = R.drawable.ic_bolt,
                            detail = stringResource(
                                if (batteryUnrestricted) R.string.alerts_battery_unrestricted else R.string.alerts_battery_restricted,
                            ),
                            color = if (batteryUnrestricted) Colors.ink else Colors.accent,
                            keepOpen = true,
                            onClick = onBatteryOptimization,
                        )
                        SheetItem(
                            label = stringResource(R.string.bg_restricted),
                            icon = R.drawable.ic_stop,
                            detail = if (checks.restricted) fix else stringResource(R.string.bg_allowed),
                            keepOpen = true,
                            onClick = { BackgroundChecks.open(context, BackgroundChecks.appDetails(context)) },
                        )
                        SheetItem(
                            label = stringResource(R.string.bg_data),
                            icon = R.drawable.ic_swap,
                            detail = if (checks.dataSaver) fix else stringResource(R.string.bg_allowed),
                            keepOpen = true,
                            onClick = { BackgroundChecks.openDataSaver(context) },
                        )
                        SheetItem(
                            label = stringResource(R.string.bg_oem),
                            icon = R.drawable.ic_open_in_new,
                            keepOpen = true,
                            onClick = { BackgroundChecks.open(context, BackgroundChecks.oemTips()) },
                        )
                    }
                    // Each check says what is wrong while it is; the last line is always there.
                    val notes = listOfNotNull(
                        R.string.notifications_not_allowed_body.takeIf { !checks.notifications },
                        R.string.bg_battery_body.takeIf { !batteryUnrestricted },
                        R.string.bg_restricted_body.takeIf { checks.restricted },
                        R.string.bg_data_body.takeIf { checks.dataSaver },
                        R.string.bg_oem_body,
                    ).map { stringResource(it) }
                    Text(
                        notes.joinToString("\n\n"),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    // Sound, vibration, the lock screen and Do Not Disturb are Android's, per channel.
                    Group(stringResource(R.string.notifications_group_channels), icons = false) {
                        for ((kind, label) in listOf(
                            AlertKind.Waiting to R.string.alerts_channel_attention,
                            AlertKind.Failed to R.string.alerts_channel_failed,
                            AlertKind.Done to R.string.alerts_channel_done,
                            AlertKind.Message to R.string.alerts_channel_messages,
                        )) {
                            SheetItem(
                                label = stringResource(label),
                                detail = if (blocked[kind] == true) stringResource(R.string.notifications_channel_off) else null,
                                keepOpen = true,
                                onClick = { context.startActivity(Alerts.systemSettings(context, kind)) },
                            )
                        }
                        SheetItem(
                            label = stringResource(R.string.alerts_channel_progress),
                            detail = if (progressOff) stringResource(R.string.notifications_channel_off) else null,
                            keepOpen = true,
                            onClick = { context.startActivity(Alerts.channelSettings(context, Alerts.CHANNEL_PROGRESS)) },
                        )
                    }
                    TileSlotsGroup()
                    // The switches above as the app comes, after a confirm. Background mode, each host's
                    // choices and Android's own settings are not this page's to reset.
                    val reset = alertPrefs.reset()
                    Group(icons = false) {
                        SheetItem(
                            label = stringResource(R.string.notifications_reset),
                            color = if (alertPrefs == reset) Colors.muted else Colors.accent,
                            enabled = alertPrefs != reset,
                            keepOpen = true,
                            onClick = { confirmReset = true },
                        )
                    }
                    Text(
                        stringResource(R.string.notifications_reset_body),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                SettingsPage.Background -> {
                    val choices = listOf(
                        Triple(BackgroundKeep.Follow, stringResource(R.string.bg_keep_host_follow), stringResource(R.string.bg_keep_host_follow_body)),
                        Triple(BackgroundKeep.Always, stringResource(R.string.bg_always), stringResource(R.string.bg_always_body)),
                        Triple(BackgroundKeep.Off, stringResource(R.string.bg_keep_host_off), stringResource(R.string.bg_keep_host_off_body)),
                    )
                    Text(
                        choices.joinToString("\n\n") { (_, name, body) -> "$name: $body" },
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    if (!alerts) {
                        Text(
                            stringResource(R.string.bg_keep_mode_off),
                            color = Colors.muted,
                            fontSize = TextStyles.label,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    if (builtIn && tailscale.enabled) {
                        val network = tailscale.backend.displayName
                        val policy = tailnetUsage.policy
                        val uses = listOf(
                            Triple(TailnetUse.WhileOpen, stringResource(R.string.tailnet_use_open), stringResource(R.string.tailnet_use_open_body)),
                            Triple(TailnetUse.WhenNeeded, stringResource(R.string.tailnet_use_needed), stringResource(R.string.tailnet_use_needed_body)),
                        )
                        val keeps = listOf(
                            Triple(BackgroundKeep.Follow, stringResource(R.string.bg_keep_tailnet_follow), stringResource(R.string.bg_keep_tailnet_follow_body)),
                            Triple(BackgroundKeep.Always, stringResource(R.string.bg_keep_tailnet_always), stringResource(R.string.bg_keep_tailnet_always_body)),
                            Triple(BackgroundKeep.Off, stringResource(R.string.bg_keep_tailnet_off), stringResource(R.string.bg_keep_tailnet_off_body)),
                        )
                        Text(
                            (uses.map { (_, name, body) -> "$name: $body" } + keeps.map { (_, name, body) -> "$name: $body" })
                                .joinToString("\n\n") + "\n\n" + stringResource(R.string.tailnet_linger_choice_body),
                            color = Colors.muted,
                            fontSize = TextStyles.label,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        Group("$network · ${stringResource(R.string.tailnet_use)}", icons = false) {
                            for ((use, name, _) in uses) {
                                SheetItem(
                                    label = name,
                                    marked = policy.use == use,
                                    keepOpen = true,
                                    onClick = { onTailnetPolicy(policy.copy(use = use)) },
                                )
                            }
                        }
                        Group("$network · ${stringResource(R.string.tailnet_linger)}", icons = false) {
                            for (linger in TailnetPolicy.LINGER_CHOICES) {
                                SheetItem(
                                    label = stringResource(
                                        when (linger) {
                                            60_000L -> R.string.linger_1
                                            TailnetPolicy.DEFAULT_LINGER_MS -> R.string.linger_5
                                            15 * 60_000L -> R.string.linger_15
                                            else -> R.string.linger_never
                                        },
                                    ),
                                    marked = policy.lingerMs == linger,
                                    keepOpen = true,
                                    onClick = { onTailnetPolicy(policy.copy(lingerMs = linger)) },
                                )
                            }
                        }
                        Group("$network · ${stringResource(R.string.bg_keep)}", icons = false) {
                            for ((keep, name, _) in keeps) {
                                SheetItem(
                                    label = name,
                                    marked = policy.keep == keep,
                                    keepOpen = true,
                                    onClick = { onTailnetPolicy(policy.copy(keep = keep)) },
                                )
                            }
                            SheetItem(
                                label = stringResource(R.string.tailnet_notify),
                                detail = stringResource(if (policy.notify) R.string.alerts_on else R.string.alerts_off),
                                keepOpen = true,
                                onClick = { onTailnetPolicy(policy.copy(notify = !policy.notify)) },
                            )
                        }
                    }
                    hosts.forEach { host ->
                        Group(host.label, icons = false) {
                            for ((keep, name, _) in choices) {
                                SheetItem(
                                    label = name,
                                    marked = background.of(host.id).keep == keep,
                                    keepOpen = true,
                                    onClick = { onBackground(host.id, keep) },
                                )
                            }
                        }
                    }
                }


                SettingsPage.Themes -> {
                    Group {
                        for (option in DesignMode.entries) {
                            SheetItem(
                                label = stringResource(option.label),
                                marked = terminalThemePreset == TerminalThemePreset.Auto &&
                                    option == designMode,
                                keepOpen = true,
                                icon = option.mark,
                                onClick = {
                                    onDesignMode(option)
                                    onTerminalThemePreset(TerminalThemePreset.Auto)
                                },
                            )
                        }
                        for (preset in TerminalThemePreset.entries) {
                            if (preset == TerminalThemePreset.Auto) continue
                            SheetItem(
                                label = stringResource(preset.label),
                                marked = preset == terminalThemePreset,
                                keepOpen = true,
                                icon = preset.mark,
                                onClick = { onTerminalThemePreset(preset) },
                            )
                        }
                    }
                    Group(stringResource(R.string.appearance_terminal)) {
                        for (option in TerminalColors.entries) {
                            SheetItem(
                                label = stringResource(option.label),
                                marked = option == terminalColors,
                                keepOpen = true,
                                icon = option.mark,
                                onClick = { onTerminalColors(option) },
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.appearance_terminal_hint),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp),
                    )
                    Group(stringResource(R.string.settings_text_size), icons = false) {
                        for (option in TextSize.entries) {
                            SheetItem(
                                label = option.label(),
                                marked = option == textSize,
                                keepOpen = true,
                                onClick = { onTextSize(option) },
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.settings_text_size_hint),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp),
                    )
                }

                SettingsPage.Terminal -> {
                    Group {
                        SheetItem(
                            label = stringResource(R.string.terminal_font_title),
                            modifier = Modifier.guideTarget(GuideSpot.SetFont),
                            icon = R.drawable.ic_settings,
                            opens = true,
                            onClick = onFontSettings,
                        )
                    }
                    Group(stringResource(R.string.settings_font_size), icons = false) {
                        DefaultTextSize(fontScale, onFontScale, Modifier.padding(start = 16.dp, end = 4.dp))
                    }
                    Text(
                        stringResource(R.string.text_size_new_tabs_hint),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Group(stringResource(R.string.clipboard_read_title), icons = false) {
                        for (option in ClipboardReadPolicy.entries) {
                            SheetItem(
                                label = stringResource(option.label),
                                marked = option == clipboardReadPolicy,
                                keepOpen = true,
                                onClick = { onClipboardReadPolicy(option) },
                            )
                        }
                    }
                    Group {
                        CategoryNavRow(
                            label = stringResource(R.string.quick_replies_title),
                            icon = R.drawable.ic_return,
                            detail = quickRepliesDetail(quickReplies),
                            onClick = { page = SettingsPage.QuickReplies },
                        )
                    }
                }

                SettingsPage.QuickReplies -> QuickRepliesPage(quickReplies, onQuickReplies, replyEditing) { replyEditing = it }

                SettingsPage.Keyboard -> {
                    Group {
                        SheetItem(
                            label = stringResource(R.string.voice_typing),
                            icon = R.drawable.ic_keyboard,
                            detail = stringResource(if (voiceTyping) R.string.filter_on else R.string.filter_off),
                            keepOpen = true,
                            onClick = { onVoiceTyping(!voiceTyping) },
                        )
                    }
                    Text(
                        stringResource(R.string.voice_typing_note),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Group {
                        SheetItem(
                            label = stringResource(R.string.autocorrect),
                            icon = R.drawable.ic_keyboard,
                            detail = stringResource(if (autocorrect) R.string.filter_on else R.string.filter_off),
                            keepOpen = true,
                            onClick = { onAutocorrect(!autocorrect) },
                        )
                    }
                    Text(
                        stringResource(R.string.autocorrect_note),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    KeyByKeyRow(screenPrefs, onScreenPrefs)
                    Group {
                        ChoiceRow(
                            stringResource(R.string.keybar_title),
                            KeyBarMode.entries,
                            keyBarMode,
                            ::choice,
                            icon = R.drawable.ic_keyboard,
                            onPick = onKeyBarMode,
                        )
                        SheetItem(
                            label = stringResource(R.string.keybar_desk_hides),
                            icon = R.drawable.ic_keyboard,
                            detail = stringResource(if (keyBarDeskHides) R.string.filter_on else R.string.filter_off),
                            keepOpen = true,
                            onClick = { onKeyBarDeskHides(!keyBarDeskHides) },
                        )
                        SheetItem(
                            label = stringResource(R.string.arrange_title),
                            modifier = Modifier.guideTarget(GuideSpot.ArrangeKeys),
                            icon = R.drawable.ic_keyboard,
                            opens = true,
                            onClick = onArrangeKeys,
                        )
                        // Tapped, or held unless the program is busy, as a choice with what each does (the
                        // old release's row). Whether the key shows at all is Arrange keys': a key stored
                        // hidden shows here as the tap it sends.
                        ChoiceRow(
                            stringResource(R.string.keybar_ctrl_c),
                            listOf(CtrlCKey.Tap, CtrlCKey.Hold),
                            if (keyBarCtrlC == CtrlCKey.Hold) CtrlCKey.Hold else CtrlCKey.Tap,
                            ::choice,
                            onPick = onKeyBarCtrlC,
                        )
                        CategoryNavRow(
                            label = stringResource(R.string.controls_title),
                            icon = R.drawable.ic_touch,
                            onClick = { page = SettingsPage.Controls },
                        )
                    }
                    KeyboardReset(
                        atDefaults = gestures == GestureSettings() && keyBarMode == KeyBarMode.Always && keyBarDeskHides &&
                            keyBarCtrlC != CtrlCKey.Hold && !autocorrect && !voiceTyping && screenPrefs.keyByKey,
                    ) {
                        onGestures(GestureSettings())
                        onKeyBarMode(KeyBarMode.Always)
                        onKeyBarDeskHides(true)
                        // Hidden is Arrange keys' to undo; only a held C-c goes back to a tap.
                        if (keyBarCtrlC == CtrlCKey.Hold) onKeyBarCtrlC(CtrlCKey.Tap)
                        onAutocorrect(false)
                        onVoiceTyping(false)
                        onScreenPrefs(screenPrefs.copy(keyByKey = true))
                    }
                }

                SettingsPage.Security -> {
                    Group {
                        SheetItem(
                            label = stringResource(R.string.security_lock),
                            modifier = Modifier.guideTarget(GuideSpot.AppLock),
                            icon = R.drawable.ic_lock,
                            detail = stringResource(if (security.lock) R.string.filter_on else R.string.filter_off),
                            keepOpen = true,
                            onClick = ::toggleLock,
                        )
                    }
                    Text(
                        lockSaid ?: firstLockProblem?.takeIf { !security.lock } ?: stringResource(R.string.security_lock_body),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Group(stringResource(R.string.security_lock_after), icons = false) {
                        for (seconds in SecurityPrefs.LOCK_AFTER) {
                            SheetItem(
                                label = stringResource(lockAfterLabel(seconds)),
                                marked = seconds == security.lockAfterSeconds,
                                enabled = security.lock,
                                keepOpen = true,
                                onClick = { onSecurity(security.copy(lockAfterSeconds = seconds)) },
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.security_wait_hint),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Group {
                        SheetItem(
                            label = stringResource(R.string.security_block_screenshots),
                            modifier = Modifier.guideTarget(GuideSpot.BlockScreenshots),
                            icon = R.drawable.ic_block,
                            detail = stringResource(if (security.blockScreenshots) R.string.filter_on else R.string.filter_off),
                            keepOpen = true,
                            onClick = { onSecurity(security.copy(blockScreenshots = !security.blockScreenshots)) },
                        )
                    }
                    Text(
                        stringResource(R.string.security_block_screenshots_body),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Text(
                        stringResource(R.string.security_note),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                SettingsPage.Controls -> TerminalControls(gestures, onGestures)
                SettingsPage.Screen -> ScreenSettings(screenPrefs, onScreenPrefs)

                SettingsPage.About -> {
                    if (BuildConfig.SELF_UPDATE) {
                        Group(stringResource(R.string.settings_group_version)) {
                            SheetItem(
                                label = stringResource(R.string.update_channel),
                                icon = R.drawable.ic_swap,
                                detail = stringResource(
                                    if (channel == UpdateChannel.Preview) R.string.update_channel_preview else R.string.update_channel_stable,
                                ),
                                keepOpen = true,
                                onClick = {
                                    val next = if (channel == UpdateChannel.Preview) UpdateChannel.Stable else UpdateChannel.Preview
                                    onChannel(next)
                                    toast(context, if (next == UpdateChannel.Preview) switchedToPreview else switchedToStable)
                                },
                            )
                            SheetItem(
                                label = stringResource(R.string.update_title),
                                modifier = Modifier.guideTarget(GuideSpot.SetUpdates),
                                icon = R.drawable.ic_arrow_down,
                                detail = updateDetail(update),
                                keepOpen = true,
                                onClick = onUpdate,
                            )
                        }
                    }
                    Group {
                        SheetItem(stringResource(R.string.settings_source), icon = R.drawable.ic_open_in_new) {
                            openLink(context, SOURCE_URL)
                        }
                    }
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
                        Text(
                            "RexPocket ${BuildConfig.VERSION_NAME}",
                            color = Colors.muted,
                            fontSize = TextStyles.label,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.settings_credits),
                            color = Colors.muted,
                            fontSize = TextStyles.label,
                            lineHeight = labelLeading,
                        )
                    }
                }
            }
        }

        // Bottom Settings Search bar on Root page (matching Screenshot 3)
        if (page == SettingsPage.Root) {
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Colors.surface)
                    .border(1.dp, Colors.edge, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(R.drawable.ic_search, Colors.muted, size = 20.dp)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (search.isEmpty()) {
                        Text(
                            stringResource(R.string.settings_search_hint),
                            color = Colors.muted,
                            fontSize = TextStyles.subhead,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = search,
                        onValueChange = { search = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Colors.ink, fontSize = TextStyles.subhead),
                        cursorBrush = SolidColor(Colors.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (search.isNotEmpty()) {
                    RoundButton(
                        R.drawable.ic_close,
                        stringResource(R.string.action_clear),
                        { search = "" },
                        tint = Colors.muted,
                        size = 32.dp,
                        iconSize = 18.dp,
                    )
                }
            }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = Colors.surface,
            title = { Text(stringResource(R.string.notifications_reset_title), color = Colors.ink) },
            text = { Text(stringResource(R.string.notifications_reset_confirm_body), color = Colors.muted) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    onAlertPrefs(alertPrefs.reset())
                }) { Text(stringResource(R.string.notifications_reset_confirm), color = Colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.action_cancel), color = Colors.muted) }
            },
        )
    }
}

/** One of the page's switches: its label, and how it reads and sets [AlertPrefs]. */
private class AlertSwitch(
    @StringRes val label: Int,
    val get: (AlertPrefs) -> Boolean,
    val set: (AlertPrefs, Boolean) -> AlertPrefs,
)

private val ALERT_SWITCHES = listOf(
    AlertSwitch(R.string.notifications_waiting, { it.waiting }, { p, on -> p.copy(waiting = on) }),
    AlertSwitch(R.string.notifications_failed, { it.failed }, { p, on -> p.copy(failed = on) }),
    AlertSwitch(R.string.notifications_done, { it.done }, { p, on -> p.copy(done = on) }),
    AlertSwitch(R.string.notifications_messages, { it.messages }, { p, on -> p.copy(messages = on) }),
    AlertSwitch(R.string.notifications_bells, { it.bells }, { p, on -> p.copy(bells = on) }),
)

internal const val WATCH_CHECK_TAG = "watch-check"

/** Whether the background-mode notification shows: not while background mode is off; hidden when Android hides it. */
internal enum class WatchCheck { ModeOff, Hidden, Shown }

internal fun watchCheck(backgroundMode: Boolean, checks: BackgroundChecks): WatchCheck = when {
    !backgroundMode -> WatchCheck.ModeOff
    !checks.watch -> WatchCheck.Hidden
    else -> WatchCheck.Shown
}

/** The page's switches as the app comes, the progress bars' among them. */
private fun AlertPrefs.reset(): AlertPrefs = AlertPrefs()

@Composable
private fun CategoryNavRow(
    label: String,
    @DrawableRes icon: Int,
    detail: String? = null,
    count: Int? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, Colors.muted, size = 24.dp)
        Spacer(Modifier.width(16.dp))
        Text(
            label,
            color = Colors.ink,
            fontSize = TextStyles.body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (count != null) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(Colors.key)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(count.toString(), color = Colors.muted, fontSize = TextStyles.label, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.width(6.dp))
        } else if (detail != null) {
            Text(detail, color = Colors.muted, fontSize = TextStyles.label, maxLines = 1)
            Spacer(Modifier.width(6.dp))
        }
        Glyph(R.drawable.ic_chevron_right, Colors.muted, Modifier.testTag(ROW_CHEVRON_TAG), size = 20.dp)
    }
}

@Composable
internal fun TextSize.label(): String =
    if (this == TextSize.System) stringResource(R.string.design_system) else "${(scale * 100).roundToInt()}%"

internal val DesignMode.label: Int
    get() = when (this) {
        DesignMode.System -> R.string.design_system
        DesignMode.Light -> R.string.design_light
        DesignMode.Dark -> R.string.design_dark
    }

private val DesignMode.mark: Int
    get() = when (this) {
        DesignMode.System -> R.drawable.ic_brightness_auto
        DesignMode.Light -> R.drawable.ic_light_mode
        DesignMode.Dark -> R.drawable.ic_dark_mode
    }

internal val TerminalColors.label: Int
    get() = when (this) {
        TerminalColors.MatchApp -> R.string.appearance_match_app
        TerminalColors.Dark -> R.string.appearance_always_dark
        TerminalColors.Light -> R.string.appearance_always_light
    }

private val TerminalColors.mark: Int
    get() = when (this) {
        TerminalColors.MatchApp -> R.drawable.ic_contrast
        TerminalColors.Dark -> R.drawable.ic_dark_mode
        TerminalColors.Light -> R.drawable.ic_light_mode
    }

internal val TerminalThemePreset.label: Int
    get() = when (this) {
        TerminalThemePreset.Auto -> R.string.theme_auto
        TerminalThemePreset.MerinoLight -> R.string.theme_merino_light
        TerminalThemePreset.SlateDark -> R.string.theme_slate_dark
        TerminalThemePreset.PureBlack -> R.string.theme_pure_black
        TerminalThemePreset.SolarizedLight -> R.string.theme_solarized_light
        TerminalThemePreset.TokyoNight -> R.string.theme_tokyo_night
        TerminalThemePreset.CatppuccinMocha -> R.string.theme_catppuccin_mocha
    }

private val ClipboardReadPolicy.label: Int
    get() = when (this) {
        ClipboardReadPolicy.Off -> R.string.clipboard_read_off
        ClipboardReadPolicy.Ask -> R.string.clipboard_read_ask
        ClipboardReadPolicy.Always -> R.string.clipboard_read_always
    }

/** What the key bar row and its picker say for each mode. */
internal fun choice(mode: KeyBarMode): Choice = when (mode) {
    KeyBarMode.Always -> Choice(R.string.keybar_always, R.drawable.ic_keyboard, R.string.keybar_always_hint)
    KeyBarMode.Keyboard -> Choice(R.string.keybar_with_keyboard, R.drawable.ic_keyboard_hide, R.string.keybar_with_keyboard_hint)
    KeyBarMode.Never -> Choice(R.string.keybar_never, R.drawable.ic_block, R.string.keybar_never_hint)
}

internal val KeyBarMode.label: Int get() = choice(this).label

internal fun lockAfterLabel(seconds: Int): Int = when (seconds) {
    0 -> R.string.security_wait_now
    60 -> R.string.security_wait_1m
    300 -> R.string.security_wait_5m
    900 -> R.string.security_wait_15m
    else -> R.string.security_wait_1h
}

/** The Security row's detail: what guards the app, each part named, so a screenshot block is not hidden behind the lock. */
@Composable
private fun securityDetail(prefs: SecurityPrefs): String = listOfNotNull(
    R.string.security_detail_locked.takeIf { prefs.lock },
    R.string.security_detail_screenshots.takeIf { prefs.blockScreenshots },
).ifEmpty { listOf(R.string.security_detail_off) }.map { stringResource(it) }.joinToString(" · ")

private val VOICE_TYPING_KEYWORDS = listOf("gboard", "voice", "mic", "microphone", "dictation")
private val AUTOCORRECT_KEYWORDS = listOf("autocorrect", "auto", "correct", "correction", "suggest", "suggestions", "keyboard")
private val CONTROLS_KEYWORDS = listOf("gesture", "gestures", "tap", "double", "long", "press", "touch", "full", "screen", "fullscreen", "select", "time")
private val SEARCH_WHITESPACE = Regex("\\s+")

internal fun matchesVoiceTypingSearch(query: String, label: String): Boolean =
    matchesKeywordSearch(query, label, VOICE_TYPING_KEYWORDS)

internal fun matchesAutocorrectSearch(query: String, label: String): Boolean =
    matchesKeywordSearch(query, label, AUTOCORRECT_KEYWORDS)

internal fun matchesControlsSearch(query: String, label: String): Boolean =
    matchesKeywordSearch(query, label, CONTROLS_KEYWORDS)

private fun matchesKeywordSearch(query: String, label: String, keywords: List<String>): Boolean {
    val loweredLabel = label.lowercase()
    if (loweredLabel.contains(query)) return true
    if (query.length < 2) return false
    return query.split(SEARCH_WHITESPACE).all { token ->
        token.isEmpty() || loweredLabel.contains(token) || keywords.any { it.startsWith(token) }
    }
}
