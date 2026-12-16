package app.rch.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Dark is the default look (SPEC §12); light and "same as the system" are options. */
enum class ThemeMode(val key: String) {
    DARK("dark"), LIGHT("light"), SYSTEM("system");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: DARK
    }
}

/** Small per-device settings (SharedPreferences, excluded from backups). */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** App language as a BCP 47 tag (`en`, `sr`, `sr-Latn`), or empty for the system language. */
    var language: String
        get() = prefs.getString(KEY_LANGUAGE, "").orEmpty()
        set(value) = prefs.edit(commit = true) { putString(KEY_LANGUAGE, value).putBoolean(KEY_LANGUAGE_CHOSEN, true) }

    /** False until the language was chosen once (by the user or the first-run default). */
    val languageChosen: Boolean get() = prefs.getBoolean(KEY_LANGUAGE_CHOSEN, false)

    private val _theme = MutableStateFlow(ThemeMode.fromKey(prefs.getString(KEY_THEME, null)))
    val theme: StateFlow<ThemeMode> = _theme.asStateFlow()

    fun setTheme(mode: ThemeMode) {
        prefs.edit { putString(KEY_THEME, mode.key) }
        _theme.value = mode
    }

    /** The guide to battery settings is shown once, after the first saved activity (SPEC §5.1). */
    var batteryGuideShown: Boolean
        get() = prefs.getBoolean(KEY_BATTERY_GUIDE, false)
        set(value) = prefs.edit { putBoolean(KEY_BATTERY_GUIDE, value) }

    companion object {
        private const val FILE = "settings"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_LANGUAGE_CHOSEN = "languageChosen"
        private const val KEY_THEME = "theme"
        private const val KEY_BATTERY_GUIDE = "batteryGuideShown"

        /** Reads only the language, before the app is set up (from attachBaseContext). */
        fun language(context: Context): String =
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_LANGUAGE, "").orEmpty()
    }
}
