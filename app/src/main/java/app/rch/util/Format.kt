package app.rch.util

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Number formatting for the app language: 5,84 km in Serbian, 5.84 km in English (SPEC §13). */
object Format {

    /** Kilometers with two decimals: 5,84. */
    fun km(meters: Double, locale: Locale = Locale.getDefault()): String =
        decimals(locale, 2).format(floorTo(meters / 1000, 2))

    /** Kilometers with one decimal, for totals: 42,2 or 1.095,4. */
    fun kmShort(meters: Double, locale: Locale = Locale.getDefault()): String =
        decimals(locale, 1).apply { isGroupingUsed = true }.format(meters / 1000)

    /** 30:21, or 1:02:03 from an hour on. */
    fun duration(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, s) else "%d:%02d".format(Locale.ROOT, m, s)
    }

    /** Whole hours and the minutes after them, for totals: 13 h 36 min. */
    fun hoursMinutes(ms: Long): Pair<Int, Int> {
        val minutes = (ms / 60_000).coerceAtLeast(0)
        return (minutes / 60).toInt() to (minutes % 60).toInt()
    }

    /** Pace in min/km (5:11), or a dash when standing or too slow to mean anything. */
    fun pace(metersPerSecond: Double?): String {
        if (metersPerSecond == null || metersPerSecond < MIN_PACE_SPEED) return NO_VALUE
        val secondsPerKm = (1000 / metersPerSecond).roundToLong()
        return "%d:%02d".format(Locale.ROOT, secondsPerKm / 60, secondsPerKm % 60)
    }

    /** Speed in km/h with one decimal: 24,3. */
    fun speed(metersPerSecond: Double?, locale: Locale = Locale.getDefault()): String =
        if (metersPerSecond == null) DASH else decimals(locale, 1).format(metersPerSecond * 3.6)

    /** Whole meters: 48. */
    fun meters(meters: Double?): String = meters?.roundToInt()?.toString() ?: DASH

    /** Whole number with grouping in the app language: 12.345 or 12,345. */
    fun count(value: Int, locale: Locale = Locale.getDefault()): String = NumberFormat.getIntegerInstance(locale).format(value)

    /** No pace yet. */
    const val NO_VALUE = "–:––"

    /** No number yet. */
    const val DASH = "–"

    /** Slower than about 55 min/km is standing, not a pace. */
    private const val MIN_PACE_SPEED = 0.3

    private fun decimals(locale: Locale, digits: Int) =
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = digits
            maximumFractionDigits = digits
            isGroupingUsed = false
        }

    /** Distance shown never runs ahead of what was covered: 5,999 km is 5,99, not 6,00. */
    private fun floorTo(value: Double, digits: Int): Double {
        var factor = 1.0
        repeat(digits) { factor *= 10 }
        return kotlin.math.floor(value * factor + 1e-9) / factor
    }
}
