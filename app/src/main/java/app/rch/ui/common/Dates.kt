package app.rch.ui.common

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

/** Dates as the screens show them, in the app language (SPEC §13). */
object Dates {
    private fun serbian(locale: Locale) = locale.language == "sr"

    /** "7–13. decembar", "30. novembar – 6. decembar" or "Dec 7–13", "Nov 30 – Dec 6"; [to] included. */
    fun range(from: LocalDate, to: LocalDate, locale: Locale, withYear: Boolean = false): String {
        val year = if (withYear) " " + to.year else ""
        return if (serbian(locale)) {
            val full = DateTimeFormatter.ofPattern("d. MMMM", locale)
            if (from.month == to.month && from.year == to.year) {
                "${from.dayOfMonth}–${full.format(to)}$year"
            } else {
                "${full.format(from)} – ${full.format(to)}$year"
            }
        } else {
            val short = DateTimeFormatter.ofPattern("MMM d", locale)
            if (from.month == to.month && from.year == to.year) {
                "${short.format(from)}–${to.dayOfMonth}$year"
            } else {
                "${short.format(from)} – ${short.format(to)}$year"
            }
        }
    }

    /** "December 2026", "децембар 2026" with a capital first letter. */
    fun month(day: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofPattern("LLLL yyyy", locale).format(day).replaceFirstChar { it.titlecase(locale) }

    /** "5. 12." or "Dec 5": a day of the current year, short. */
    fun dayShort(day: LocalDate, locale: Locale): String =
        if (serbian(locale)) "${day.dayOfMonth}. ${day.monthValue}." else DateTimeFormatter.ofPattern("MMM d", locale).format(day)

    /** The whole date, as the system writes it: "5. 12. 2026." or "Dec 5, 2026". */
    fun dayMedium(day: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(day)

    /** One letter for a weekday: P, U, S… or M, T, W… */
    fun weekdayLetter(day: LocalDate, locale: Locale): String =
        day.dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, locale).uppercase(locale)

    /** One letter for a month: J, F, M… */
    fun monthLetter(day: LocalDate, locale: Locale): String =
        day.month.getDisplayName(TextStyle.NARROW_STANDALONE, locale).uppercase(locale)
}
