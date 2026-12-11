package app.rch

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * English and Serbian Latin must have the same strings with the same placeholders (SPEC §13).
 * Serbian Cyrillic is generated from the Latin file at build time, so it always matches too.
 */
class StringsTest {

    private val english = parse(File("src/main/res/values/strings.xml"))
    private val latin = parse(File("src/main/res/values-b+sr+Latn/strings.xml"))

    @Test
    fun sameKeys() {
        assertEquals("keys missing in Serbian Latin", emptySet<String>(), english.keys - latin.keys)
        assertEquals("keys missing in English", emptySet<String>(), latin.keys - english.keys)
    }

    @Test
    fun samePlaceholders() {
        english.forEach { (key, text) ->
            val other = latin[key] ?: return@forEach
            assertEquals("placeholders differ in '$key'", placeholders(text), placeholders(other))
        }
    }

    private fun placeholders(text: String): List<String> =
        Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[a-zA-Z]""").findAll(text).map { it.value }.sorted().toList()

    private fun parse(file: File): Map<String, String> {
        val string = Regex("""<string\s+name="([^"]+)"([^>]*)>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
        return string.findAll(file.readText())
            .filterNot { it.groupValues[2].contains("translatable=\"false\"") }
            .associate { it.groupValues[1] to it.groupValues[3] }
    }
}
