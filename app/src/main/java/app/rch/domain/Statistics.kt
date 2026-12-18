package app.rch.domain

import app.rch.data.local.ActivityEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** The periods of the statistics screen (SPEC §7). */
enum class StatsPeriod { WEEK, MONTH, YEAR, ALL }

/** Totals of a set of activities (SPEC §7). [timeMs] is the time each activity shows first ([timerMs]). */
data class Totals(
    val count: Int = 0,
    val distanceM: Double = 0.0,
    val timeMs: Long = 0,
    val ascentM: Double = 0.0,
    val longest: ActivityEntity? = null,
) {
    /** Average speed over the whole time, in m/s; null without time. */
    val avgSpeed: Double? get() = if (timeMs > 0 && distanceM > 0) distanceM / (timeMs / 1000.0) else null

    companion object {
        fun of(activities: List<ActivityEntity>): Totals = Totals(
            count = activities.size,
            distanceM = activities.sumOf { it.distanceM },
            timeMs = activities.sumOf { it.timerMs() },
            ascentM = activities.sumOf { it.ascentM },
            longest = activities.maxByOrNull { it.distanceM },
        )
    }
}

/** One bar of the distance chart: a day, a month or a year, with the distance of each sport. */
data class Bucket(val start: LocalDate, val distanceBySport: Map<Sport, Double>) {
    val distanceM: Double get() = distanceBySport.values.sum()
}

data class SportShare(val sport: Sport, val distanceM: Double, val count: Int, val fraction: Double)

/**
 * Change against the previous period. For the period that is still going on, both sides end on the
 * same day of their period ("Dec 1–11 against Nov 1–11"); a finished period is compared whole.
 */
data class Comparison(val previous: Totals, val previousStart: LocalDate, val partial: Boolean) {
    /** Distance change in percent, or null when the previous period had none. */
    fun distanceChange(current: Totals): Int? =
        if (previous.distanceM <= 0) null else Math.round((current.distanceM / previous.distanceM - 1) * 100).toInt()
}

/** Everything the statistics screen shows for one period and sport filter. */
data class StatsReport(
    val period: StatsPeriod,
    /** First day of the period, and the first day after it. ALL spans the first to the last active year. */
    val from: LocalDate,
    val until: LocalDate,
    val sport: Sport?,
    val totals: Totals,
    val comparison: Comparison?,
    val buckets: List<Bucket>,
    val shares: List<SportShare>,
    /** Days with at least one activity, and the sport with the longest distance that day. */
    val activeDays: Map<LocalDate, Sport>,
    /** Days of the period up to today (all of them for a past period). */
    val daysSoFar: Int,
    /** Whether the period goes on after today (the next arrow is off). */
    val isCurrent: Boolean,
    /** Whether there is anything before this period (the previous arrow is on). */
    val hasEarlier: Boolean,
)

/** Statistics are computed on the phone from the activities (SPEC §2.3, §7). */
object Statistics {

    /** The local date of the start, in the zone the activity was recorded in. */
    fun ActivityEntity.localDate(fallback: ZoneId): LocalDate =
        Instant.ofEpochMilli(startTime).atZone(zoneOf(zoneId, fallback)).toLocalDate()

    fun zoneOf(id: String, fallback: ZoneId): ZoneId = runCatching { ZoneId.of(id) }.getOrDefault(fallback)

    /** First day of the period that holds [day], and the first day after it. */
    fun window(period: StatsPeriod, day: LocalDate): Pair<LocalDate, LocalDate> = when (period) {
        StatsPeriod.WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let { it to it.plusWeeks(1) }
        StatsPeriod.MONTH -> day.withDayOfMonth(1).let { it to it.plusMonths(1) }
        StatsPeriod.YEAR -> day.withDayOfYear(1).let { it to it.plusYears(1) }
        StatsPeriod.ALL -> LocalDate.MIN to LocalDate.MAX
    }

    /** A day in the period before or after the one holding [day]. */
    fun shift(period: StatsPeriod, day: LocalDate, by: Int): LocalDate = when (period) {
        StatsPeriod.WEEK -> day.plusWeeks(by.toLong())
        StatsPeriod.MONTH -> day.plusMonths(by.toLong())
        StatsPeriod.YEAR -> day.plusYears(by.toLong())
        StatsPeriod.ALL -> day
    }

    /**
     * The report for the period holding [anchor]. [activities] are all saved activities, any order;
     * [sport] null means every sport.
     */
    fun report(
        activities: List<ActivityEntity>,
        period: StatsPeriod,
        anchor: LocalDate,
        today: LocalDate,
        sport: Sport?,
        zone: ZoneId,
    ): StatsReport {
        val dated = activities
            .filter { sport == null || it.sport == sport.key }
            .map { it to it.localDate(zone) }
        val firstDay = dated.minOfOrNull { it.second }

        val (from, until) = if (period == StatsPeriod.ALL) {
            val firstYear = (firstDay ?: today).year
            LocalDate.of(firstYear, 1, 1) to LocalDate.of(maxOf(today.year, dated.maxOfOrNull { it.second.year } ?: 0) + 1, 1, 1)
        } else {
            window(period, anchor)
        }
        val inPeriod = dated.filter { it.second >= from && it.second < until }
        val items = inPeriod.map { it.first }
        val totals = Totals.of(items)
        val isCurrent = today < until
        val daysSoFar = ChronoUnit.DAYS.between(from, if (isCurrent) today.plusDays(1) else until).toInt().coerceAtLeast(0)

        val comparison = if (period == StatsPeriod.ALL) null else {
            val prevFrom = shift(period, from, -1)
            // Same number of days into the previous period, never past its end.
            val prevUntil = if (isCurrent) minOf(prevFrom.plusDays(daysSoFar.toLong()), from) else from
            val previous = dated.filter { it.second >= prevFrom && it.second < prevUntil }.map { it.first }
            Comparison(Totals.of(previous), prevFrom, partial = isCurrent)
        }

        val buckets = when (period) {
            StatsPeriod.WEEK, StatsPeriod.MONTH -> generateSequence(from) { it.plusDays(1) }.takeWhile { it < until }
                .map { day -> bucket(day, inPeriod.filter { it.second == day }) }.toList()
            StatsPeriod.YEAR -> (0 until 12).map { m ->
                val month = from.plusMonths(m.toLong())
                bucket(month, inPeriod.filter { YearMonth.from(it.second) == YearMonth.from(month) })
            }
            StatsPeriod.ALL -> (from.year until until.year).map { y ->
                bucket(LocalDate.of(y, 1, 1), inPeriod.filter { it.second.year == y })
            }
        }

        val total = totals.distanceM
        val shares = Sport.entries.mapNotNull { s ->
            val of = items.filter { it.sport == s.key }
            if (of.isEmpty()) null else {
                val d = of.sumOf { it.distanceM }
                SportShare(s, d, of.size, if (total > 0) d / total else of.size.toDouble() / items.size)
            }
        }

        val activeDays = inPeriod.groupBy { it.second }.mapValues { (_, day) ->
            day.groupBy { it.first.sport }
                .maxBy { (_, list) -> list.sumOf { it.first.distanceM } + list.size * 1e-3 }
                .key.let { Sport.fromKey(it) ?: Sport.RUN }
        }

        return StatsReport(
            period = period,
            from = from,
            until = until,
            sport = sport,
            totals = totals,
            comparison = comparison,
            buckets = buckets,
            shares = shares,
            activeDays = activeDays,
            daysSoFar = daysSoFar,
            isCurrent = isCurrent,
            hasEarlier = firstDay != null && firstDay < from,
        )
    }

    private fun bucket(start: LocalDate, items: List<Pair<ActivityEntity, LocalDate>>): Bucket {
        val bySport = mutableMapOf<Sport, Double>()
        for ((a, _) in items) {
            val s = Sport.fromKey(a.sport) ?: continue
            bySport[s] = (bySport[s] ?: 0.0) + a.distanceM
        }
        return Bucket(start, bySport)
    }
}
