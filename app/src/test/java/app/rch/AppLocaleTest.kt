package app.rch

import app.rch.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class AppLocaleTest {

    @Test
    fun serbianCyrillicPhoneGetsCyrillic() {
        assertEquals(AppLocale.SERBIAN_CYRILLIC, AppLocale.firstRunChoice(Locale.forLanguageTag("sr-RS")))
        assertEquals(AppLocale.SERBIAN_CYRILLIC, AppLocale.firstRunChoice(Locale.forLanguageTag("sr-Cyrl-RS")))
    }

    @Test
    fun serbianLatinCroatianAndBosnianGetLatin() {
        assertEquals(AppLocale.SERBIAN_LATIN, AppLocale.firstRunChoice(Locale.forLanguageTag("sr-Latn-RS")))
        assertEquals(AppLocale.SERBIAN_LATIN, AppLocale.firstRunChoice(Locale.forLanguageTag("hr-HR")))
        assertEquals(AppLocale.SERBIAN_LATIN, AppLocale.firstRunChoice(Locale.forLanguageTag("bs-BA")))
    }

    @Test
    fun otherLanguagesFollowTheSystem() {
        assertEquals(AppLocale.SYSTEM, AppLocale.firstRunChoice(Locale.forLanguageTag("en-US")))
        assertEquals(AppLocale.SYSTEM, AppLocale.firstRunChoice(Locale.forLanguageTag("de-DE")))
    }

    @Test
    fun darkIsTheDefaultTheme() {
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey(null))
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey("something else"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromKey("light"))
    }
}
