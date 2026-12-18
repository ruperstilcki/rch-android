package app.rch.domain

import app.rch.data.local.ActivityEntity
import app.rch.data.local.ActivityStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class MedalsTest {
    private val zone = ZoneId.of("Europe/Belgrade")

    private var n = 0
    private fun activity(
        sport: Sport,
        km: Double,
        day: LocalDate,
        ascent: Double = 0.0,
        maxAlt: Double? = null,
        hour: Int = 8,
        zoneId: ZoneId = zone,
    ) = ActivityEntity(
        id = "a${n++}",
        sport = sport.key,
        status = ActivityStatus.SAVED,
        startTime = LocalDateTime.of(day, java.time.LocalTime.of(hour, 0)).atZone(zoneId).toInstant().toEpochMilli(),
        zoneId = zoneId.id,
        distanceM = km * 1000,
        ascentM = ascent,
        maxAltM = maxAlt,
        elapsedMs = 3_600_000,
        movingMs = 3_600_000,
        updatedAt = 0,
    )

    private fun board(list: List<ActivityEntity>, efforts: Map<String, Map<Int, Long>> = emptyMap(), today: LocalDate) =
        Medals.board(Medals.prepare(list, efforts, zone), today)

    private fun MedalBoard.find(id: String) = all.first { it.type.id == id }

    @Test
    fun `records keep every time they were beaten`() {
        val a = activity(Sport.RUN, 6.0, LocalDate.of(2026, 3, 1))
        val b = activity(Sport.RUN, 12.0, LocalDate.of(2026, 4, 1))
        val c = activity(Sport.RUN, 5.0, LocalDate.of(2026, 5, 1))
        val efforts = mapOf(
            a.id to mapOf(1_000 to 300_000L, 5_000 to 1_600_000L),
            b.id to mapOf(1_000 to 290_000L, 5_000 to 1_550_000L, 10_000 to 3_200_000L),
            c.id to mapOf(1_000 to 295_000L, 5_000 to 1_500_000L),
        )
        val records = Medals.records(Medals.prepare(listOf(c, a, b), efforts, zone)).getValue(Sport.RUN)
        val fiveK = records.first { it.kind == RecordKind.Fastest(5_000) }
        assertEquals(listOf(a.id, b.id, c.id), fiveK.history.map { it.activityId })
        assertEquals(1_500_000.0, fiveK.best!!.value, 0.0)
        val oneK = records.first { it.kind == RecordKind.Fastest(1_000) }
        assertEquals(listOf(a.id, b.id), oneK.history.map { it.activityId })
        assertEquals(b.id, records.first { it.kind == RecordKind.Longest }.best!!.activityId)
        assertNull(records.first { it.kind == RecordKind.Fastest(42_195) }.best)
    }

    @Test
    fun `a stretch faster than the sport allows is not a record`() {
        val a = activity(Sport.RUN, 5.0, LocalDate.of(2026, 3, 1))
        // 1 km in 60 s is 16.7 m/s: a GPS error.
        val records = Medals.records(Medals.prepare(listOf(a), mapOf(a.id to mapOf(1_000 to 60_000L)), zone))
        assertNull(records.getValue(Sport.RUN).first { it.kind == RecordKind.Fastest(1_000) }.best)
    }

    @Test
    fun `firsts have the date of the activity that did it`() {
        val list = listOf(
            activity(Sport.RUN, 4.0, LocalDate.of(2025, 3, 2)),
            activity(Sport.RUN, 10.5, LocalDate.of(2025, 6, 1)),
            activity(Sport.RIDE, 62.0, LocalDate.of(2025, 7, 1), ascent = 1_100.0),
        )
        val b = board(list, today = LocalDate.of(2026, 1, 10))
        assertEquals(LocalDate.of(2025, 3, 2), b.find("first.run").earned!!.date)
        assertEquals(LocalDate.of(2025, 6, 1), b.find("first.run.5000").earned!!.date)
        assertEquals(LocalDate.of(2025, 6, 1), b.find("first.run.10000").earned!!.date)
        assertFalse(b.find("first.run.21097").isEarned)
        assertEquals(10_500.0 / 21_097, b.find("first.run.21097").progress, 1e-9)
        assertEquals(LocalDate.of(2025, 7, 1), b.find("first.ride.50000").earned!!.date)
        assertEquals(LocalDate.of(2025, 7, 1), b.find("first.ascent.1000").earned!!.date)
        assertFalse(b.find("first.hike").isEarned)
    }

    @Test
    fun `totals are earned by the activity that crossed the line`() {
        val days = (1..12).map { LocalDate.of(2026, 1, 1).plusWeeks(it.toLong()) }
        val list = days.map { activity(Sport.RUN, 10.0, it, ascent = 100.0) }
        val b = board(list, today = LocalDate.of(2026, 6, 1))
        assertEquals(days[4], b.find("total.run.50").earned!!.date)
        assertEquals(days[9], b.find("total.run.100").earned!!.date)
        val next = b.find("total.run.250")
        assertFalse(next.isEarned)
        assertEquals(120_000.0, next.current, 0.01)
        assertEquals(days[9], b.find("total.ascent.1000").earned!!.date)
    }

    @Test
    fun `day streaks and the current streak`() {
        val today = LocalDate.of(2026, 12, 11)
        val old = (0 until 7).map { activity(Sport.RUN, 3.0, LocalDate.of(2026, 10, 1).plusDays(it.toLong())) }
        // Up to yesterday, four days in a row: the streak still counts today.
        val recent = (1..4).map { activity(Sport.HIKE, 5.0, today.minusDays(it.toLong())) }
        val b = board(old + recent, today = today)
        assertEquals(LocalDate.of(2026, 10, 3), b.find("streak.days.3").earned!!.date)
        assertEquals(LocalDate.of(2026, 10, 7), b.find("streak.days.7").earned!!.date)
        assertFalse(b.find("streak.days.14").isEarned)
        assertEquals(4, b.currentDayStreak)
        assertEquals(4.0 / 14, b.find("streak.days.14").progress, 1e-9)

        // Two days without anything: the streak is over.
        assertEquals(0, board(old + recent, today = today.plusDays(2)).currentDayStreak)
    }

    @Test
    fun `week streaks start on Monday`() {
        // A Sunday, then the Monday after it: two weeks in a row.
        val sunday = LocalDate.of(2026, 11, 1)
        val list = (0 until 4).map { activity(Sport.RIDE, 20.0, sunday.plusWeeks(it.toLong())) } +
            activity(Sport.RUN, 5.0, sunday.plusDays(22))
        val b = board(list, today = LocalDate.of(2026, 11, 25))
        assertEquals(LocalDate.of(2026, 11, 22), b.find("streak.weeks.4").earned!!.date)
        assertEquals(5, b.currentWeekStreak)
    }

    @Test
    fun `monthly challenges, this month and earlier ones`() {
        val today = LocalDate.of(2026, 12, 11)
        val november = (1..12).map { activity(Sport.RUN, 5.0, LocalDate.of(2026, 11, it)) }
        val december = listOf(
            activity(Sport.RUN, 21.0, LocalDate.of(2026, 12, 1)),
            activity(Sport.RUN, 24.3, LocalDate.of(2026, 12, 6)),
            activity(Sport.HIKE, 8.0, LocalDate.of(2026, 12, 7)),
            activity(Sport.HIKE, 9.0, LocalDate.of(2026, 12, 8)),
            activity(Sport.HIKE, 10.0, LocalDate.of(2026, 12, 9)),
        )
        val b = board(november + december, today = today)
        assertEquals(YearMonth.of(2026, 12), b.month)
        val run = b.challenges.first { (it.type as MedalType.Challenge).goal == ChallengeGoal.RUN_50_KM }
        assertFalse(run.isEarned)
        assertEquals(45_300.0, run.current, 0.01)
        assertTrue(b.challenges.first { (it.type as MedalType.Challenge).goal == ChallengeGoal.HIKES_3 }.isEarned)
        // November: 60 km of running and 12 active days, both met on the 10th and the 12th.
        assertEquals(listOf("challenge.2026-11.run50", "challenge.2026-11.days12"), b.pastChallenges.map { it.type.id })
        assertEquals(LocalDate.of(2026, 11, 10), b.pastChallenges[0].earned!!.date)
        // Two months with 4 challenges each.
        val fixed = b.records.values.sumOf { it.size } + b.firsts.size + b.streaks.size + b.totals.size
        assertEquals(fixed + 8, b.totalCount)
        assertNotNull(b.featuredChallenge)
        assertEquals(run, b.featuredChallenge)
    }

    @Test
    fun `next medal is the closest one`() {
        val list = listOf(activity(Sport.RUN, 46.3, LocalDate.of(2026, 12, 1)))
        val b = board(list, today = LocalDate.of(2026, 12, 11))
        assertEquals("total.run.50", b.next!!.type.id)
    }

    @Test
    fun `a beaten record is a new medal to celebrate`() {
        val a = activity(Sport.RUN, 6.0, LocalDate.of(2026, 3, 1))
        val b = activity(Sport.RUN, 6.0, LocalDate.of(2026, 4, 1))
        val efforts = mapOf(a.id to mapOf(5_000 to 1_600_000L), b.id to mapOf(5_000 to 1_500_000L))
        val before = board(listOf(a), efforts, LocalDate.of(2026, 4, 2)).find("pr.run.5000").seenKey
        val after = board(listOf(a, b), efforts, LocalDate.of(2026, 4, 2)).find("pr.run.5000").seenKey
        assertEquals("pr.run.5000@${a.id}", before)
        assertEquals("pr.run.5000@${b.id}", after)
        assertEquals("first.run", board(listOf(a, b), efforts, LocalDate.of(2026, 4, 2)).find("first.run").seenKey)
    }

    @Test
    fun `nothing yet`() {
        val b = board(emptyList(), today = LocalDate.of(2026, 12, 11))
        assertEquals(0, b.earnedCount)
        assertTrue(b.all.none { it.isEarned })
        assertNull(b.next)
        assertEquals(0, b.currentDayStreak)
    }
}
