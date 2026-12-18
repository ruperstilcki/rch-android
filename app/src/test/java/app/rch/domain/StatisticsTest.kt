package app.rch.domain

import app.rch.data.local.ActivityEntity
import app.rch.data.local.ActivityStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class StatisticsTest {
    private val zone = ZoneId.of("Europe/Belgrade")
    private val today = LocalDate.of(2026, 12, 11) // a Friday

    private fun activity(
        id: String,
        sport: Sport,
        km: Double,
        start: LocalDateTime,
        ascent: Double = 0.0,
        movingMin: Long = 30,
        zoneId: ZoneId = zone,
    ) = ActivityEntity(
        id = id,
        sport = sport.key,
        status = ActivityStatus.SAVED,
        startTime = start.atZone(zoneId).toInstant().toEpochMilli(),
        zoneId = zoneId.id,
        distanceM = km * 1000,
        ascentM = ascent,
        elapsedMs = movingMin * 60_000 + 120_000,
        activeMs = movingMin * 60_000 + 60_000,
        movingMs = movingMin * 60_000,
        updatedAt = 0,
    )

    private val list = listOf(
        activity("d1", Sport.RUN, 6.0, LocalDateTime.of(2026, 12, 1, 7, 0), ascent = 20.0),
        activity("d2a", Sport.RIDE, 18.5, LocalDateTime.of(2026, 12, 2, 17, 0), ascent = 120.0, movingMin = 45),
        activity("d2b", Sport.RUN, 4.6, LocalDateTime.of(2026, 12, 2, 7, 0)),
        activity("d5", Sport.RIDE, 62.3, LocalDateTime.of(2026, 12, 5, 9, 0), ascent = 540.0, movingMin = 150),
        activity("d6", Sport.HIKE, 11.2, LocalDateTime.of(2026, 12, 6, 9, 0), ascent = 620.0, movingMin = 200),
        activity("d10", Sport.RUN, 10.0, LocalDateTime.of(2026, 12, 10, 7, 0), ascent = 40.0, movingMin = 52),
        activity("nov3", Sport.RUN, 5.0, LocalDateTime.of(2026, 11, 3, 7, 0)),
        activity("nov11", Sport.RIDE, 40.0, LocalDateTime.of(2026, 11, 11, 9, 0), movingMin = 90),
        activity("nov20", Sport.RUN, 21.1, LocalDateTime.of(2026, 11, 20, 9, 0), movingMin = 110),
        activity("y2025", Sport.RUN, 42.2, LocalDateTime.of(2025, 4, 20, 9, 0), movingMin = 240),
    )

    @Test
    fun monthTotalsAndLongest() {
        val r = Statistics.report(list, StatsPeriod.MONTH, today, today, null, zone)
        assertEquals(LocalDate.of(2026, 12, 1), r.from)
        assertEquals(LocalDate.of(2027, 1, 1), r.until)
        assertEquals(6, r.totals.count)
        assertEquals(112_600.0, r.totals.distanceM, 0.01)
        assertEquals(1_340.0, r.totals.ascentM, 0.01)
        // Running and cycling show moving time; hiking shows the time without manual pauses.
        assertEquals((30 + 45 + 30 + 150 + 201 + 52) * 60_000L, r.totals.timeMs)
        assertEquals("d5", r.totals.longest?.id)
        assertEquals(31, r.buckets.size)
        assertEquals(23_100.0, r.buckets[1].distanceM, 0.01)
        assertEquals(11, r.daysSoFar)
        assertTrue(r.isCurrent)
        assertTrue(r.hasEarlier)
    }

    @Test
    fun currentMonthIsComparedWithTheSameDaysOfTheLastOne() {
        val r = Statistics.report(list, StatsPeriod.MONTH, today, today, null, zone)
        val c = r.comparison!!
        assertTrue(c.partial)
        // November 1–11: 5 km and 40 km; the 20th is later than the 11th.
        assertEquals(2, c.previous.count)
        assertEquals(45_000.0, c.previous.distanceM, 0.01)
        assertEquals(150, c.distanceChange(r.totals))
    }

    @Test
    fun pastMonthIsComparedWhole() {
        val november = Statistics.report(list, StatsPeriod.MONTH, LocalDate.of(2026, 11, 15), today, null, zone)
        assertFalse(november.isCurrent)
        assertFalse(november.comparison!!.partial)
        assertEquals(30, november.daysSoFar)
        assertEquals(3, november.totals.count)
        // October had nothing to compare with.
        assertNull(november.comparison.distanceChange(november.totals))
    }

    @Test
    fun weekStartsOnMonday() {
        val r = Statistics.report(list, StatsPeriod.WEEK, today, today, null, zone)
        assertEquals(LocalDate.of(2026, 12, 7), r.from)
        assertEquals(7, r.buckets.size)
        assertEquals(1, r.totals.count)
        assertEquals(10_000.0, r.buckets[3].distanceM, 0.01)
        assertEquals(5, r.daysSoFar)
    }

    @Test
    fun sportFilterAndShares() {
        val r = Statistics.report(list, StatsPeriod.MONTH, today, today, Sport.RUN, zone)
        assertEquals(3, r.totals.count)
        assertEquals(1, r.shares.size)

        val all = Statistics.report(list, StatsPeriod.MONTH, today, today, null, zone)
        val share = all.shares.associateBy { it.sport }
        assertEquals(80_800.0, share.getValue(Sport.RIDE).distanceM, 0.01)
        assertEquals(1.0, all.shares.sumOf { it.fraction }, 1e-9)
        // Two activities on the 2nd: the ride is longer, so the day is a cycling day.
        assertEquals(Sport.RIDE, all.activeDays[LocalDate.of(2026, 12, 2)])
        assertEquals(5, all.activeDays.size)
    }

    @Test
    fun yearHasTwelveMonthsAndAllHasEveryYear() {
        val year = Statistics.report(list, StatsPeriod.YEAR, today, today, null, zone)
        assertEquals(12, year.buckets.size)
        assertEquals(66_100.0, year.buckets[10].distanceM, 0.01)

        val all = Statistics.report(list, StatsPeriod.ALL, today, today, null, zone)
        assertEquals(listOf(2025, 2026), all.buckets.map { it.start.year })
        assertEquals(list.size, all.totals.count)
        assertNull(all.comparison)
        assertFalse(all.hasEarlier)
    }

    @Test
    fun dayIsTheDayWhereTheActivityTookPlace() {
        // 23:30 in New York on Dec 9 is already Dec 10 in Belgrade; it counts as Dec 9.
        val ny = ZoneId.of("America/New_York")
        val late = activity("ny", Sport.RUN, 5.0, LocalDateTime.of(2026, 12, 9, 23, 30), zoneId = ny)
        val r = Statistics.report(listOf(late), StatsPeriod.WEEK, today, today, null, zone)
        assertEquals(5_000.0, r.buckets[2].distanceM, 0.01)
    }

    @Test
    fun nothingRecorded() {
        val r = Statistics.report(emptyList(), StatsPeriod.ALL, today, today, null, zone)
        assertEquals(0, r.totals.count)
        assertNull(r.totals.avgSpeed)
        assertEquals(1, r.buckets.size)
        assertTrue(r.shares.isEmpty())
    }
}
