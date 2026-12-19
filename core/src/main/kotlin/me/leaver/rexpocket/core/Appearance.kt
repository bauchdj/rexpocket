package me.leaver.rexpocket.core

/**
 * The terminal pane's default colours: the app's own (its theme, whichever preset), or always dark
 * or always light whatever the app is. A program's own colours are its own either way. Stored by
 * [pref] in the app's preferences (`terminal_colors`); a missing or unknown name is [MatchApp],
 * which is what the app did before there was a setting.
 */
enum class TerminalColors(val pref: String) {
    MatchApp("app"), Dark("dark"), Light("light");

    /** Whether the pane draws dark, when the app is [appDark]. */
    fun isDark(appDark: Boolean): Boolean = when (this) {
        MatchApp -> appDark
        Dark -> true
        Light -> false
    }

    companion object {
        fun fromPref(value: String?): TerminalColors = entries.firstOrNull { it.pref == value } ?: MatchApp
    }
}
