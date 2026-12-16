package app.rch.domain

import app.rch.data.local.ActivityEntity
import app.rch.util.TextSearch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class Period { ALL, THIS_WEEK, THIS_MONTH, THIS_YEAR, LAST_YEAR }

/** Distance ranges of the filter; [minM] inclusive, [maxM] exclusive. */
enum class DistanceRange(val minM: Double, val maxM: Double) {
    ANY(0.0, Double.MAX_VALUE),
    UNDER_5(0.0, 5_000.0),
    FROM_5_TO_10(5_000.0, 10_000.0),
    FROM_10_TO_20(10_000.0, 20_000.0),
    OVER_20(20_000.0, Double.MAX_VALUE),
}

/** Search and filters of the activity list (SPEC §6). */
data class ActivityFilter(
    val query: String = "",
    val sport: Sport? = null,
    val period: Period = Period.ALL,
    val distance: DistanceRange = DistanceRange.ANY,
) {
    val isEmpty: Boolean get() = query.isBlank() && sport == null && period == Period.ALL && distance == DistanceRange.ANY

    fun apply(activities: List<ActivityEntity>, today: LocalDate, zone: ZoneId): List<ActivityEntity> {
        val (from, until) = range(today)
        return activities.filter { a ->
            (sport == null || a.sport == sport.key) &&
                a.distanceM >= distance.minM && a.distanceM < distance.maxM &&
                Instant.ofEpochMilli(a.startTime).atZone(zone).toLocalDate().let { it >= from && it < until } &&
                TextSearch.matches(query, listOf(a.title, a.note, a.place))
        }
    }

    /** First day included, first day after. */
    private fun range(today: LocalDate): Pair<LocalDate, LocalDate> = when (period) {
        Period.ALL -> LocalDate.MIN to LocalDate.MAX
        Period.THIS_WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let { it to it.plusWeeks(1) }
        Period.THIS_MONTH -> today.withDayOfMonth(1).let { it to it.plusMonths(1) }
        Period.THIS_YEAR -> today.withDayOfYear(1).let { it to it.plusYears(1) }
        Period.LAST_YEAR -> today.withDayOfYear(1).minusYears(1).let { it to it.plusYears(1) }
    }
}

/** One month of the list, with its totals. */
data class MonthGroup(
    val month: YearMonth,
    val activities: List<ActivityEntity>,
    val distanceM: Double,
    val timeMs: Long,
)

/** Groups a list sorted newest first by the month of the start, in [zone]. */
fun groupByMonth(activities: List<ActivityEntity>, zone: ZoneId): List<MonthGroup> =
    activities
        .groupBy { YearMonth.from(Instant.ofEpochMilli(it.startTime).atZone(zone)) }
        .map { (month, items) -> MonthGroup(month, items, items.sumOf { it.distanceM }, items.sumOf { it.timerMs() }) }

/** The time the activity shows first: moving time where auto-pause works, otherwise without pauses. */
fun ActivityEntity.timerMs(): Long {
    val s = Sport.fromKey(sport) ?: Sport.RUN
    return if (s.rules.autoPause && movingMs > 0) movingMs else activeMs.takeIf { it > 0 } ?: elapsedMs
}
