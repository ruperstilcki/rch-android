package app.rch

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import app.rch.data.Settings
import java.util.Locale

/**
 * App language: English, Serbian Cyrillic (`sr`) or Serbian Latin (`sr-Latn`), or the system's
 * (SPEC §13). Android 13+ keeps it as the per-app language; older versions get it by wrapping the
 * activity's context.
 */
object AppLocale {
    const val SYSTEM = ""
    const val ENGLISH = "en"
    const val SERBIAN_CYRILLIC = "sr"
    const val SERBIAN_LATIN = "sr-Latn"
    val choices = listOf(SYSTEM, ENGLISH, SERBIAN_CYRILLIC, SERBIAN_LATIN)

    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = Settings.language(base).ifEmpty { return base }
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(Locale.forLanguageTag(tag)))
        return base.createConfigurationContext(config)
    }

    fun current(context: Context): String =
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()
                .let { tags -> choices.firstOrNull { it.isNotEmpty() && tags.equals(it, ignoreCase = true) } ?: SYSTEM }
        } else {
            Settings.language(context)
        }

    fun set(activity: Activity, settings: Settings, tag: String) {
        settings.language = tag
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        } else {
            activity.recreate()
        }
    }

    /** The language picked on first run, from the phone's language (SPEC §13). */
    fun firstRunChoice(system: Locale): String = when {
        system.language == "sr" && system.script.equals("Latn", ignoreCase = true) -> SERBIAN_LATIN
        system.language == "sr" -> SERBIAN_CYRILLIC
        system.language in setOf("hr", "bs", "sh", "cnr") -> SERBIAN_LATIN
        else -> SYSTEM
    }

    /** Runs once: a phone in Serbian, Croatian or Bosnian gets Serbian; anything else follows the system. */
    fun applyFirstRunDefault(context: Context, settings: Settings) {
        if (settings.languageChosen) return
        val tag = firstRunChoice(Locale.getDefault())
        settings.language = tag
        if (tag.isNotEmpty() && Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
        }
    }
}
