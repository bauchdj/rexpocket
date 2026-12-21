package me.leaver.rexpocket.ui.guide

import androidx.annotation.StringRes
import me.leaver.rexpocket.BuildConfig
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.BarKey
import me.leaver.rexpocket.ui.SettingsPage

// Help's one list: what a person may want to do, where it is, and the control to point at. Adding a
// feature to Help is an entry here, its four strings in guide_strings.xml (in each language), and
// Modifier.guideTarget on the control. GuideEntriesTest checks the list is whole: every spot is
// pointed at, every entry has strings of its own.

/** What Help's list groups its entries under. */
internal enum class GuideSection(@StringRes val title: Int) {
    Home(R.string.guide_section_home),
    Terminal(R.string.guide_section_terminal),
    Gestures(R.string.guide_section_gestures),
    Keys(R.string.guide_section_keys),
    Notifications(R.string.guide_section_notifications),
    Tailnet(R.string.guide_section_tailnet),
    Settings(R.string.guide_section_settings),
}

/**
 * Where a control lives: the screen, and the sheet or page on it the guide opens. [needsHost] places
 * are a host's own (its sheet); [terminal] places need a tab on screen.
 */
internal enum class GuidePlace(val terminal: Boolean = false, val needsHost: Boolean = false) {
    /** The home as it is: its filters and its buttons. */
    Home,

    /** The All list from its top, where the hosts' own buttons are. */
    HomeList,

    /** The end of the All list, where a host is added. */
    HomeEnd,
    HostSheet(needsHost = true),

    /** Settings' first page, and the pages under it. */
    Settings,
    SettingsGeneral,
    SettingsNotifications,
    SettingsTerminal,
    SettingsKeyboard,
    SettingsControls,
    SettingsSecurity,
    SettingsAbout,

    /** The pane and the bars round it, and the sheet and key bar the guide opens over it. */
    Terminal(terminal = true),
    TermMenu(terminal = true),
    KeyBar(terminal = true),
}

/** The settings page a place is on; null for one that is not in Settings. */
internal fun GuidePlace.settingsPage(): SettingsPage? = when (this) {
    GuidePlace.Settings -> SettingsPage.Root
    GuidePlace.SettingsGeneral -> SettingsPage.General
    GuidePlace.SettingsNotifications -> SettingsPage.Notifications
    GuidePlace.SettingsTerminal -> SettingsPage.Terminal
    GuidePlace.SettingsKeyboard -> SettingsPage.Keyboard
    GuidePlace.SettingsControls -> SettingsPage.Controls
    GuidePlace.SettingsSecurity -> SettingsPage.Security
    GuidePlace.SettingsAbout -> SettingsPage.About
    GuidePlace.Home, GuidePlace.HomeList, GuidePlace.HomeEnd, GuidePlace.HostSheet,
    GuidePlace.Terminal, GuidePlace.TermMenu, GuidePlace.KeyBar,
    -> null
}

/** A control Help can point at; the control carries `Modifier.guideTarget(spot)`. */
internal enum class GuideSpot {
    // The home.
    HomeNeedsYou, HomeActivity, HomeFilters, HomeSearch, HomeSettings, HomeAddHost, HomeImportHosts,
    HostActions, HostNew,

    // A host's sheet.
    HostEdit,

    // Settings and the pages it opens.
    SetTailnet, SetFont, SetThemes, SetUpdates, SetDiagnostics, SetHelp,
    AlertsSwitch, GestureTap, ArrangeKeys, AppLock, BlockScreenshots,

    // The terminal, its key bar and its ⋮ menu.
    Pane, TermTitle, KeyReturn, KeyInsertPath, KeyCtrl, KeyPalette, KeyAttach, KeyCompose,
    TermFind, TermFullScreen, TermTextSize, TermSplit, TermCopyOutput, TermInsertPath, TermNewTab,
    TermMuteTab, TermHelp,
}

/** One thing a person may want to do: its words, and the [spot] in the [place] that does it. */
internal class GuideEntry(
    val id: String,
    val section: GuideSection,
    @StringRes val title: Int,
    /** One line: where it is and how, the spotlight's caption and the list row's second line. */
    @StringRes val hint: Int,
    /** Two or three sentences on the entry's page. */
    @StringRes val body: Int,
    /** Words people may search with that the title does not have, space separated. */
    @StringRes val keywords: Int,
    val place: GuidePlace,
    val spot: GuideSpot,
    /** False in a build the feature is not in: the entry is not listed, found or pointed at. */
    val available: Boolean = true,
)

/** One step of the quick tour: a control on the home, and what to say about it. */
internal class TourStep(val place: GuidePlace, val spot: GuideSpot, @StringRes val title: Int, @StringRes val hint: Int)

private fun entry(
    id: String,
    section: GuideSection,
    title: Int,
    hint: Int,
    body: Int,
    keywords: Int,
    place: GuidePlace,
    spot: GuideSpot,
    available: Boolean = true,
) = GuideEntry(id, section, title, hint, body, keywords, place, spot, available)

internal val ALL_ENTRIES: List<GuideEntry> = listOf(
    // Home and hosts.
    entry("add_host", GuideSection.Home, R.string.guide_add_host_title, R.string.guide_add_host_hint, R.string.guide_add_host_body, R.string.guide_add_host_keys, GuidePlace.HomeEnd, GuideSpot.HomeAddHost),
    entry("host_link", GuideSection.Home, R.string.guide_host_link_title, R.string.guide_host_link_hint, R.string.guide_host_link_body, R.string.guide_host_link_keys, GuidePlace.HomeEnd, GuideSpot.HomeImportHosts),
    entry("needs_you", GuideSection.Home, R.string.guide_needs_you_title, R.string.guide_needs_you_hint, R.string.guide_needs_you_body, R.string.guide_needs_you_keys, GuidePlace.Home, GuideSpot.HomeNeedsYou),
    entry("activity", GuideSection.Home, R.string.guide_activity_title, R.string.guide_activity_hint, R.string.guide_activity_body, R.string.guide_activity_keys, GuidePlace.Home, GuideSpot.HomeActivity),
    entry("search", GuideSection.Home, R.string.guide_search_title, R.string.guide_search_hint, R.string.guide_search_body, R.string.guide_search_keys, GuidePlace.Home, GuideSpot.HomeSearch),
    entry("new_session", GuideSection.Home, R.string.guide_new_session_title, R.string.guide_new_session_hint, R.string.guide_new_session_body, R.string.guide_new_session_keys, GuidePlace.HomeList, GuideSpot.HostNew),
    entry("edit_host", GuideSection.Home, R.string.guide_edit_host_title, R.string.guide_edit_host_hint, R.string.guide_edit_host_body, R.string.guide_edit_host_keys, GuidePlace.HostSheet, GuideSpot.HostEdit),

    // The terminal.
    entry("text_size", GuideSection.Terminal, R.string.guide_text_size_title, R.string.guide_text_size_hint, R.string.guide_text_size_body, R.string.guide_text_size_keys, GuidePlace.TermMenu, GuideSpot.TermTextSize),
    entry("palette", GuideSection.Terminal, R.string.guide_palette_title, R.string.guide_palette_hint, R.string.guide_palette_body, R.string.guide_palette_keys, GuidePlace.KeyBar, GuideSpot.KeyPalette),
    entry("rex_actions", GuideSection.Terminal, R.string.guide_rex_actions_title, R.string.guide_rex_actions_hint, R.string.guide_rex_actions_body, R.string.guide_rex_actions_keys, GuidePlace.KeyBar, GuideSpot.KeyPalette),
    entry("insert_path", GuideSection.Terminal, R.string.guide_insert_path_title, R.string.guide_insert_path_hint, R.string.guide_insert_path_body, R.string.guide_insert_path_keys, GuidePlace.TermMenu, GuideSpot.TermInsertPath),
    entry("send_file", GuideSection.Terminal, R.string.guide_send_file_title, R.string.guide_send_file_hint, R.string.guide_send_file_body, R.string.guide_send_file_keys, GuidePlace.KeyBar, GuideSpot.KeyAttach),
    entry("find", GuideSection.Terminal, R.string.guide_find_title, R.string.guide_find_hint, R.string.guide_find_body, R.string.guide_find_keys, GuidePlace.TermMenu, GuideSpot.TermFind),
    entry("split", GuideSection.Terminal, R.string.guide_split_title, R.string.guide_split_hint, R.string.guide_split_body, R.string.guide_split_keys, GuidePlace.TermMenu, GuideSpot.TermSplit),
    entry("switch_tab", GuideSection.Terminal, R.string.guide_switch_tab_title, R.string.guide_switch_tab_hint, R.string.guide_switch_tab_body, R.string.guide_switch_tab_keys, GuidePlace.Terminal, GuideSpot.TermTitle),
    entry("new_tab", GuideSection.Terminal, R.string.guide_new_tab_title, R.string.guide_new_tab_hint, R.string.guide_new_tab_body, R.string.guide_new_tab_keys, GuidePlace.TermMenu, GuideSpot.TermNewTab),
    entry("copy_output", GuideSection.Terminal, R.string.guide_copy_output_title, R.string.guide_copy_output_hint, R.string.guide_copy_output_body, R.string.guide_copy_output_keys, GuidePlace.TermMenu, GuideSpot.TermCopyOutput),
    entry("full_screen", GuideSection.Terminal, R.string.guide_full_screen_title, R.string.guide_full_screen_hint, R.string.guide_full_screen_body, R.string.guide_full_screen_keys, GuidePlace.TermMenu, GuideSpot.TermFullScreen),
    entry("composer", GuideSection.Terminal, R.string.guide_composer_title, R.string.guide_composer_hint, R.string.guide_composer_body, R.string.guide_composer_keys, GuidePlace.KeyBar, GuideSpot.KeyCompose),

    // Gestures and long presses: each on the control it is made on.
    entry("pinch", GuideSection.Gestures, R.string.guide_pinch_title, R.string.guide_pinch_hint, R.string.guide_pinch_body, R.string.guide_pinch_keys, GuidePlace.Terminal, GuideSpot.Pane),
    entry("swipe_panes", GuideSection.Gestures, R.string.guide_swipe_panes_title, R.string.guide_swipe_panes_hint, R.string.guide_swipe_panes_body, R.string.guide_swipe_panes_keys, GuidePlace.Terminal, GuideSpot.Pane),
    entry("long_press_select", GuideSection.Gestures, R.string.guide_long_press_select_title, R.string.guide_long_press_select_hint, R.string.guide_long_press_select_body, R.string.guide_long_press_select_keys, GuidePlace.Terminal, GuideSpot.Pane),
    entry("double_tap", GuideSection.Gestures, R.string.guide_double_tap_title, R.string.guide_double_tap_hint, R.string.guide_double_tap_body, R.string.guide_double_tap_keys, GuidePlace.Terminal, GuideSpot.Pane),
    entry("hold_return", GuideSection.Gestures, R.string.guide_hold_return_title, R.string.guide_hold_return_hint, R.string.guide_hold_return_body, R.string.guide_hold_return_keys, GuidePlace.KeyBar, GuideSpot.KeyReturn),
    entry("hold_ctrl", GuideSection.Gestures, R.string.guide_hold_ctrl_title, R.string.guide_hold_ctrl_hint, R.string.guide_hold_ctrl_body, R.string.guide_hold_ctrl_keys, GuidePlace.KeyBar, GuideSpot.KeyCtrl),
    entry("gesture_settings", GuideSection.Gestures, R.string.guide_gesture_settings_title, R.string.guide_gesture_settings_hint, R.string.guide_gesture_settings_body, R.string.guide_gesture_settings_keys, GuidePlace.SettingsControls, GuideSpot.GestureTap),

    // The key bar.
    entry("insert_path_key", GuideSection.Keys, R.string.guide_insert_path_key_title, R.string.guide_insert_path_key_hint, R.string.guide_insert_path_key_body, R.string.guide_insert_path_key_keys, GuidePlace.KeyBar, GuideSpot.KeyInsertPath),
    entry("arrange_keys", GuideSection.Keys, R.string.guide_arrange_keys_title, R.string.guide_arrange_keys_hint, R.string.guide_arrange_keys_body, R.string.guide_arrange_keys_keys, GuidePlace.SettingsKeyboard, GuideSpot.ArrangeKeys),

    // Notifications.
    entry("alerts", GuideSection.Notifications, R.string.guide_alerts_title, R.string.guide_alerts_hint, R.string.guide_alerts_body, R.string.guide_alerts_keys, GuidePlace.SettingsNotifications, GuideSpot.AlertsSwitch),
    entry("mute_tab", GuideSection.Notifications, R.string.guide_mute_tab_title, R.string.guide_mute_tab_hint, R.string.guide_mute_tab_body, R.string.guide_mute_tab_keys, GuidePlace.TermMenu, GuideSpot.TermMuteTab),

    // The tailnet.
    entry("tailnet", GuideSection.Tailnet, R.string.guide_tailnet_title, R.string.guide_tailnet_hint, R.string.guide_tailnet_body, R.string.guide_tailnet_keys, GuidePlace.SettingsGeneral, GuideSpot.SetTailnet),

    // Settings and security.
    entry("app_lock", GuideSection.Settings, R.string.guide_app_lock_title, R.string.guide_app_lock_hint, R.string.guide_app_lock_body, R.string.guide_app_lock_keys, GuidePlace.SettingsSecurity, GuideSpot.AppLock),
    entry("screenshots", GuideSection.Settings, R.string.guide_screenshots_title, R.string.guide_screenshots_hint, R.string.guide_screenshots_body, R.string.guide_screenshots_keys, GuidePlace.SettingsSecurity, GuideSpot.BlockScreenshots),
    entry("appearance", GuideSection.Settings, R.string.guide_appearance_title, R.string.guide_appearance_hint, R.string.guide_appearance_body, R.string.guide_appearance_keys, GuidePlace.Settings, GuideSpot.SetThemes),
    entry("font", GuideSection.Settings, R.string.guide_font_title, R.string.guide_font_hint, R.string.guide_font_body, R.string.guide_font_keys, GuidePlace.SettingsTerminal, GuideSpot.SetFont),
    entry("updates", GuideSection.Settings, R.string.guide_updates_title, R.string.guide_updates_hint, R.string.guide_updates_body, R.string.guide_updates_keys, GuidePlace.SettingsAbout, GuideSpot.SetUpdates, available = BuildConfig.SELF_UPDATE),
    entry("diagnostics", GuideSection.Settings, R.string.guide_diagnostics_title, R.string.guide_diagnostics_hint, R.string.guide_diagnostics_body, R.string.guide_diagnostics_keys, GuidePlace.Settings, GuideSpot.SetDiagnostics),
)

/** Every entry this build has. */
internal val GUIDE_ENTRIES: List<GuideEntry> = ALL_ENTRIES.filter { it.available }

/** The quick tour, on the home: a step whose control is not there is skipped. */
internal val TOUR_STEPS: List<TourStep> = listOf(
    TourStep(GuidePlace.Home, GuideSpot.HomeFilters, R.string.guide_tour_filters_title, R.string.guide_tour_filters_hint),
    TourStep(GuidePlace.HomeList, GuideSpot.HostNew, R.string.guide_tour_new_title, R.string.guide_tour_new_hint),
    TourStep(GuidePlace.HomeList, GuideSpot.HostActions, R.string.guide_tour_rows_title, R.string.guide_tour_rows_hint),
    TourStep(GuidePlace.Home, GuideSpot.HomeSearch, R.string.guide_tour_search_title, R.string.guide_tour_search_hint),
    TourStep(GuidePlace.Home, GuideSpot.HomeSettings, R.string.guide_tour_settings_title, R.string.guide_tour_settings_hint),
)

/** The rows that open Help itself: tagged, though no entry points at them, for a test to find. */
internal val GUIDE_ENTRY_POINTS: Set<GuideSpot> = setOf(GuideSpot.SetHelp, GuideSpot.TermHelp)

internal fun guideEntry(id: String): GuideEntry? = GUIDE_ENTRIES.firstOrNull { it.id == id }

/** The spot of a key of the key bar, for the entries about one. */
internal fun guideSpotOf(key: BarKey): GuideSpot? = when (key) {
    BarKey.Enter -> GuideSpot.KeyReturn
    BarKey.InsertPath -> GuideSpot.KeyInsertPath
    BarKey.Ctrl -> GuideSpot.KeyCtrl
    BarKey.Attach -> GuideSpot.KeyAttach
    BarKey.CommandPalette -> GuideSpot.KeyPalette
    BarKey.ComposeInput -> GuideSpot.KeyCompose
    else -> null
}
