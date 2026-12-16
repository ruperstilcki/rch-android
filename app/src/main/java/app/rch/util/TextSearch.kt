package app.rch.util

import java.text.Normalizer

/**
 * Search that ignores case, script and marks (SPEC §6): "beograd" finds "Београд" and "Beograd",
 * "cacak" finds "Čačak". Serbian Cyrillic becomes Latin and Latin loses its marks.
 */
object TextSearch {
    private val CYRILLIC = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'ђ' to "dj", 'е' to "e", 'ж' to "z",
        'з' to "z", 'и' to "i", 'ј' to "j", 'к' to "k", 'л' to "l", 'љ' to "lj", 'м' to "m", 'н' to "n",
        'њ' to "nj", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'ћ' to "c", 'у' to "u",
        'ф' to "f", 'х' to "h", 'ц' to "c", 'ч' to "c", 'џ' to "dz", 'ш' to "s",
    )
    private val MARKS = Regex("\\p{M}+")

    fun normalize(text: String): String {
        val lower = text.lowercase()
        val latin = StringBuilder(lower.length)
        for (c in lower) {
            when (c) {
                'đ' -> latin.append("dj")
                else -> latin.append(CYRILLIC[c] ?: c)
            }
        }
        return MARKS.replace(Normalizer.normalize(latin, Normalizer.Form.NFD), "")
    }

    /** Every word of [query] is somewhere in [fields]. An empty query matches everything. */
    fun matches(query: String, fields: List<String?>): Boolean {
        val words = normalize(query).split(' ', '\t', ',').filter { it.isNotBlank() }
        if (words.isEmpty()) return true
        val haystack = fields.filterNotNull().joinToString("\n") { normalize(it) }
        return words.all { it in haystack }
    }
}
