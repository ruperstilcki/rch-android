package app.rch.domain

import app.rch.data.local.ActivityEntity
import app.rch.domain.Statistics.localDate
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

// ---- Personal records (SPEC §8.1) -----------------------------------------------------------------

/** What a record measures. [Fastest] is the best time over [meters]; the others are the biggest value. */
sealed interface RecordKind {
    data class Fastest(val meters: Int) : RecordKind
    data object Longest : RecordKind
    data object MostAscent : RecordKind
    data object Highest : RecordKind
}

/** The records of each sport, in the order the screen shows them. */
val Sport.recordKinds: List<RecordKind>
    get() = when (this) {
        Sport.RUN -> listOf(1_000, 5_000, 10_000, 21_097, 42_195).map { RecordKind.Fastest(it) } +
            listOf(RecordKind.Longest, RecordKind.MostAscent)
        Sport.RIDE -> listOf(10_000, 20_000, 40_000, 100_000).map { RecordKind.Fastest(it) } +
            listOf(RecordKind.Longest, RecordKind.MostAscent)
        Sport.HIKE -> listOf(RecordKind.Longest, RecordKind.MostAscent, RecordKind.Highest)
    }

/** One time a record was set or beaten: [value] is ms for [RecordKind.Fastest], meters otherwise. */
data class RecordEntry(val activityId: String, val startTime: Long, val date: LocalDate, val value: Double)

/** A record with every time it was beaten, oldest first; the last entry is the record now. */
data class PersonalRecord(val sport: Sport, val kind: RecordKind, val history: List<RecordEntry>) {
    val best: RecordEntry? get() = history.lastOrNull()
}

/** An activity as records and medals see it; [efforts] is null until its track was measured. */
data class MedalActivity(val activity: ActivityEntity, val sport: Sport, val date: LocalDate, val efforts: Map<Int, Long>?)

// ---- Medals (SPEC §8.2) -------------------------------------------------------------------------

enum class MedalCategory { RECORDS, FIRSTS, STREAKS, TOTALS, CHALLENGES }

/** The goals of every month (SPEC §8.2, "mesečni izazovi"). */
enum class ChallengeGoal(val key: String, val sport: Sport?, val target: Double) {
    RUN_50_KM("run50", Sport.RUN, 50_000.0),
    RIDE_200_KM("ride200", Sport.RIDE, 200_000.0),
    HIKES_3("hike3", Sport.HIKE, 3.0),
    ACTIVE_12_DAYS("days12", null, 12.0),
}

/** What a medal is for; [id] is stable, so the phone remembers which medals it has shown. */
sealed interface MedalType {
    val id: String
    val category: MedalCategory
    val sport: Sport?

    data class Record(override val sport: Sport, val kind: RecordKind) : MedalType {
        override val id = "pr.${sport.key}." + when (kind) {
            is RecordKind.Fastest -> kind.meters.toString()
            RecordKind.Longest -> "longest"
            RecordKind.MostAscent -> "ascent"
            RecordKind.Highest -> "highest"
        }
        override val category = MedalCategory.RECORDS
    }

    data class FirstActivity(override val sport: Sport) : MedalType {
        override val id = "first.${sport.key}"
        override val category = MedalCategory.FIRSTS
    }

    data class FirstDistance(override val sport: Sport, val meters: Int) : MedalType {
        override val id = "first.${sport.key}.$meters"
        override val category = MedalCategory.FIRSTS
    }

    data class FirstAscent(val meters: Int) : MedalType {
        override val id = "first.ascent.$meters"
        override val category = MedalCategory.FIRSTS
        override val sport: Sport? = null
    }

    data class DayStreak(val days: Int) : MedalType {
        override val id = "streak.days.$days"
        override val category = MedalCategory.STREAKS
        override val sport: Sport? = null
    }

    data class WeekStreak(val weeks: Int) : MedalType {
        override val id = "streak.weeks.$weeks"
        override val category = MedalCategory.STREAKS
        override val sport: Sport? = null
    }

    data class TotalDistance(override val sport: Sport, val km: Int) : MedalType {
        override val id = "total.${sport.key}.$km"
        override val category = MedalCategory.TOTALS
    }

    data class TotalAscent(val meters: Int) : MedalType {
        override val id = "total.ascent.$meters"
        override val category = MedalCategory.TOTALS
        override val sport: Sport? = null
    }

    data class Challenge(val month: YearMonth, val goal: ChallengeGoal) : MedalType {
        override val id = "challenge.$month.${goal.key}"
        override val category = MedalCategory.CHALLENGES
        override val sport: Sport? = goal.sport
    }
}

/** When a medal was earned: the activity that did it. */
data class Earned(val activityId: String, val startTime: Long, val date: LocalDate)

/**
 * One medal: earned or not, and how far along. [current] and [target] are in the goal's unit:
 * meters, days, weeks or activities. A record medal carries its [record].
 */
data class Medal(
    val type: MedalType,
    val earned: Earned?,
    val current: Double,
    val target: Double,
    val record: PersonalRecord? = null,
) {
    val isEarned: Boolean get() = earned != null
    val progress: Double get() = if (earned != null) 1.0 else if (target > 0) (current / target).coerceIn(0.0, 1.0) else 0.0

    /**
     * What the phone remembers as shown. A record gets a new key every time it is beaten, so a new
     * best is celebrated like a new medal.
     */
    val seenKey: String? get() = earned?.let { if (record != null) "${type.id}@${it.activityId}" else type.id }
}

data class MedalBoard(
    /** Records of each sport, then firsts, streaks and totals. */
    val records: Map<Sport, List<Medal>>,
    val firsts: List<Medal>,
    val streaks: List<Medal>,
    val totals: List<Medal>,
    /** This month's challenges, earned or not. */
    val challenges: List<Medal>,
    val month: YearMonth,
    /** Challenges of earlier months that were met, newest first. */
    val pastChallenges: List<Medal>,
    val earnedCount: Int,
    val totalCount: Int,
    /** Current streaks: days and weeks in a row up to today (or yesterday, this week or last week). */
    val currentDayStreak: Int,
    val currentWeekStreak: Int,
) {
    val all: List<Medal> get() = records.values.flatten() + firsts + streaks + totals + challenges + pastChallenges

    /** The medal that is closest to being earned (Home's "next medal"); records and challenges aside. */
    val next: Medal? get() = (firsts + totals + streaks).filter { !it.isEarned && it.current > 0 }.maxByOrNull { it.progress }

    /** This month's challenge to show on Home: the closest one not met yet, or one that was met. */
    val featuredChallenge: Medal?
        get() = challenges.filter { !it.isEarned && it.current > 0 }.maxByOrNull { it.progress }
            ?: challenges.firstOrNull { !it.isEarned && it.type.sport == null }
            ?: challenges.firstOrNull { it.isEarned }
}

object Medals {
    val DAY_STREAKS = listOf(3, 7, 14, 30, 100)
    val WEEK_STREAKS = listOf(4, 12, 26, 52)
    val RUN_TOTALS_KM = listOf(50, 100, 250, 500, 1_000, 2_500, 5_000)
    val RIDE_TOTALS_KM = listOf(100, 250, 500, 1_000, 2_500, 5_000, 10_000)
    val HIKE_TOTALS_KM = listOf(25, 50, 100, 250, 500)
    val ASCENT_TOTALS_M = listOf(1_000, 8_849, 25_000, 50_000, 100_000)
    val FIRST_DISTANCES = mapOf(
        Sport.RUN to listOf(5_000, 10_000, 21_097, 42_195),
        Sport.RIDE to listOf(50_000, 100_000),
    )
    const val FIRST_ASCENT_M = 1_000

    /** Activities with their local dates and measured efforts, oldest first. */
    fun prepare(activities: List<ActivityEntity>, efforts: Map<String, Map<Int, Long>>, zone: ZoneId): List<MedalActivity> =
        activities.mapNotNull { a ->
            val sport = Sport.fromKey(a.sport) ?: return@mapNotNull null
            MedalActivity(a, sport, a.localDate(zone), efforts[a.id])
        }.sortedBy { it.activity.startTime }

    // ---- Records ----

    fun records(items: List<MedalActivity>): Map<Sport, List<PersonalRecord>> =
        Sport.entries.associateWith { sport ->
            val ofSport = items.filter { it.sport == sport }
            sport.recordKinds.map { kind -> PersonalRecord(sport, kind, history(ofSport, sport, kind)) }
        }

    private fun history(items: List<MedalActivity>, sport: Sport, kind: RecordKind): List<RecordEntry> {
        val out = mutableListOf<RecordEntry>()
        var best: Double? = null
        for (m in items) {
            val value = valueOf(m, sport, kind) ?: continue
            val better = when {
                best == null -> true
                kind is RecordKind.Fastest -> value < best
                else -> value > best
            }
            if (better) {
                best = value
                out += RecordEntry(m.activity.id, m.activity.startTime, m.date, value)
            }
        }
        return out
    }

    private fun valueOf(m: MedalActivity, sport: Sport, kind: RecordKind): Double? = when (kind) {
        is RecordKind.Fastest -> m.efforts?.get(kind.meters)?.takeIf { ms ->
            // Faster than the sport allows is a GPS error, not a record.
            ms > 0 && kind.meters / (ms / 1000.0) <= sport.rules.maxSpeed
        }?.toDouble()
        RecordKind.Longest -> m.activity.distanceM.takeIf { it > 0 }
        RecordKind.MostAscent -> m.activity.ascentM.takeIf { it >= 1 }
        RecordKind.Highest -> m.activity.maxAltM
    }

    // ---- The whole board ----

    fun board(items: List<MedalActivity>, today: LocalDate): MedalBoard {
        val records = records(items).mapValues { (_, list) ->
            list.map { r ->
                val best = r.best
                Medal(
                    type = MedalType.Record(r.sport, r.kind),
                    earned = best?.let { Earned(it.activityId, it.startTime, it.date) },
                    current = 0.0,
                    target = 0.0,
                    record = r,
                )
            }
        }

        val firsts = buildList {
            for (sport in Sport.entries) {
                val first = items.firstOrNull { it.sport == sport }
                add(Medal(MedalType.FirstActivity(sport), first?.earned(), if (first != null) 1.0 else 0.0, 1.0))
                for (meters in FIRST_DISTANCES[sport].orEmpty()) {
                    val ofSport = items.filter { it.sport == sport }
                    val hit = ofSport.firstOrNull { it.activity.distanceM >= meters }
                    val longest = ofSport.maxOfOrNull { it.activity.distanceM } ?: 0.0
                    add(Medal(MedalType.FirstDistance(sport, meters), hit?.earned(), longest, meters.toDouble()))
                }
            }
            val hit = items.firstOrNull { it.activity.ascentM >= FIRST_ASCENT_M }
            val most = items.maxOfOrNull { it.activity.ascentM } ?: 0.0
            add(Medal(MedalType.FirstAscent(FIRST_ASCENT_M), hit?.earned(), most, FIRST_ASCENT_M.toDouble()))
        }

        val streaks = streaks(items, today)

        val totals = buildList {
            fun cumulative(list: List<MedalActivity>, value: (MedalActivity) -> Double, targets: List<Double>, type: (Int) -> MedalType) {
                var sum = 0.0
                val earned = mutableMapOf<Int, Earned>()
                for (m in list) {
                    sum += value(m)
                    targets.forEachIndexed { i, t -> if (sum >= t && i !in earned) earned[i] = m.earned() }
                }
                targets.forEachIndexed { i, t -> add(Medal(type(i), earned[i], sum, t)) }
            }
            cumulative(items.filter { it.sport == Sport.RUN }, { it.activity.distanceM }, RUN_TOTALS_KM.map { it * 1000.0 }) {
                MedalType.TotalDistance(Sport.RUN, RUN_TOTALS_KM[it])
            }
            cumulative(items.filter { it.sport == Sport.RIDE }, { it.activity.distanceM }, RIDE_TOTALS_KM.map { it * 1000.0 }) {
                MedalType.TotalDistance(Sport.RIDE, RIDE_TOTALS_KM[it])
            }
            cumulative(items.filter { it.sport == Sport.HIKE }, { it.activity.distanceM }, HIKE_TOTALS_KM.map { it * 1000.0 }) {
                MedalType.TotalDistance(Sport.HIKE, HIKE_TOTALS_KM[it])
            }
            cumulative(items, { it.activity.ascentM }, ASCENT_TOTALS_M.map { it.toDouble() }) {
                MedalType.TotalAscent(ASCENT_TOTALS_M[it])
            }
        }

        val thisMonth = YearMonth.from(today)
        val byMonth = items.groupBy { YearMonth.from(it.date) }
        val challenges = ChallengeGoal.entries.map { challenge(thisMonth, it, byMonth[thisMonth].orEmpty()) }
        val firstMonth = items.firstOrNull()?.let { YearMonth.from(it.date) }
        val past = byMonth.keys.filter { it < thisMonth }.sortedDescending().flatMap { month ->
            ChallengeGoal.entries.map { challenge(month, it, byMonth[month].orEmpty()) }.filter { it.isEarned }
        }
        val months = if (firstMonth == null || firstMonth > thisMonth) 1 else
            (thisMonth.year - firstMonth.year) * 12 + thisMonth.monthValue - firstMonth.monthValue + 1

        val fixed = records.values.flatten() + firsts + streaks.medals + totals
        return MedalBoard(
            records = records,
            firsts = firsts,
            streaks = streaks.medals,
            totals = totals,
            challenges = challenges,
            month = thisMonth,
            pastChallenges = past,
            earnedCount = fixed.count { it.isEarned } + challenges.count { it.isEarned } + past.size,
            totalCount = fixed.size + months * ChallengeGoal.entries.size,
            currentDayStreak = streaks.currentDays,
            currentWeekStreak = streaks.currentWeeks,
        )
    }

    private fun MedalActivity.earned() = Earned(activity.id, activity.startTime, date)

    private fun challenge(month: YearMonth, goal: ChallengeGoal, items: List<MedalActivity>): Medal {
        var value = 0.0
        val days = mutableSetOf<LocalDate>()
        var earned: Earned? = null
        for (m in items) {
            when (goal) {
                ChallengeGoal.RUN_50_KM, ChallengeGoal.RIDE_200_KM -> if (m.sport == goal.sport) value += m.activity.distanceM
                ChallengeGoal.HIKES_3 -> if (m.sport == Sport.HIKE) value += 1
                ChallengeGoal.ACTIVE_12_DAYS -> {
                    days += m.date
                    value = days.size.toDouble()
                }
            }
            if (earned == null && value >= goal.target) earned = m.earned()
        }
        return Medal(MedalType.Challenge(month, goal), earned, value, goal.target)
    }

    private class Streaks(val medals: List<Medal>, val currentDays: Int, val currentWeeks: Int)

    /** Days and weeks in a row with any activity; a week starts on Monday. */
    private fun streaks(items: List<MedalActivity>, today: LocalDate): Streaks {
        val firstOfDay = linkedMapOf<LocalDate, MedalActivity>()
        for (m in items) firstOfDay.putIfAbsent(m.date, m)
        val days = firstOfDay.keys.sorted()

        val dayEarned = mutableMapOf<Int, Earned>()
        var run = 0
        var prev: LocalDate? = null
        for (day in days) {
            run = if (prev != null && day == prev.plusDays(1)) run + 1 else 1
            for (n in DAY_STREAKS) if (run >= n && n !in dayEarned) dayEarned[n] = firstOfDay.getValue(day).earned()
            prev = day
        }
        val last = days.lastOrNull()
        val currentDays = if (last != null && (last == today || last == today.minusDays(1))) run else 0

        val monday = { d: LocalDate -> d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
        val firstOfWeek = linkedMapOf<LocalDate, MedalActivity>()
        for (day in days) firstOfWeek.putIfAbsent(monday(day), firstOfDay.getValue(day))
        val weekEarned = mutableMapOf<Int, Earned>()
        var weekRun = 0
        var prevWeek: LocalDate? = null
        for (week in firstOfWeek.keys) {
            weekRun = if (prevWeek != null && week == prevWeek.plusWeeks(1)) weekRun + 1 else 1
            for (n in WEEK_STREAKS) if (weekRun >= n && n !in weekEarned) {
                // Earned on the first active day of the week that completed it.
                weekEarned[n] = firstOfWeek.getValue(week).earned()
            }
            prevWeek = week
        }
        val thisWeek = monday(today)
        val currentWeeks = if (prevWeek != null && (prevWeek == thisWeek || prevWeek == thisWeek.minusWeeks(1))) weekRun else 0

        val medals = DAY_STREAKS.map { Medal(MedalType.DayStreak(it), dayEarned[it], currentDays.toDouble(), it.toDouble()) } +
            WEEK_STREAKS.map { Medal(MedalType.WeekStreak(it), weekEarned[it], currentWeeks.toDouble(), it.toDouble()) }
        return Streaks(medals, currentDays, currentWeeks)
    }
}
