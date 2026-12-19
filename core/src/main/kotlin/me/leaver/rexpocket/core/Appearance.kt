package me.leaver.rexpocket.core

// The three appearance choices a settings backup carries, by the names the file gives them: the
// app's light or dark, the terminal's colours, and the size of the app's text. The app keeps its own
// types for them (a theme preset also dresses the whole app); the backup's names are what a file
// says, and what another build of RexPocket wrote.

/** The appearance choices of a settings backup. */
data class Appearance(
    val app: AppTheme = AppTheme.System,
    val terminal: TerminalColors = TerminalColors.MatchApp,
    val text: AppTextSize = AppTextSize.System,
)

/** The size of the app's own text, a step on top of the phone's font size. */
enum class AppTextSize(val pref: String) {
    System("system"), Smaller("85"), Larger("115"), Large("130"), Largest("150");

    companion object {
        fun fromPref(value: String?): AppTextSize = entries.firstOrNull { it.pref == value } ?: System
    }
}

/** The app's appearance: the phone's, or always one of the two. */
enum class AppTheme(val pref: String) {
    System("system"), Light("light"), Dark("dark");

    companion object {
        fun fromPref(value: String?): AppTheme = entries.firstOrNull { it.pref == value } ?: System
    }
}

/**
 * The terminal's default colours: the app's paper and ink, or always dark or always light whatever
 * the app is.
 */
enum class TerminalColors(val pref: String) {
    MatchApp("app"), Dark("dark"), Light("light");

    companion object {
        fun fromPref(value: String?): TerminalColors = entries.firstOrNull { it.pref == value } ?: MatchApp
    }
}
