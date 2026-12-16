package app.rch.domain

import app.rch.data.local.ActivityEntity
import app.rch.data.local.ActivityStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class ActivityFilterTest {
    private val zone = ZoneId.of("Europe/Belgrade")
    private val today = LocalDate.of(2026, 12, 16) // a Wednesday

    private fun activity(id: String, sport: Sport, km: Double, start: LocalDateTime, title: String = "", place: String? = null) =
        ActivityEntity(
            id = id,
            sport = sport.key,
            status = ActivityStatus.SAVED,
            startTime = start.atZone(zone).toInstant().toEpochMilli(),
            zoneId = zone.id,
            distanceM = km * 1000,
            elapsedMs = 3_600_000,
            activeMs = 3_500_000,
            movingMs = 3_000_000,
            title = title,
            place = place,
            updatedAt = 0,
        )

    private val list = listOf(
        activity("today", Sport.RUN, 5.2, LocalDateTime.of(2026, 12, 16, 7, 0), "Jutarnje trčanje", "Београд"),
        activity("monday", Sport.RIDE, 32.0, LocalDateTime.of(2026, 12, 14, 0, 30), "Noćna vožnja", "Novi Sad"),
        activity("sunday", Sport.HIKE, 12.0, LocalDateTime.of(2026, 12, 13, 10, 0), "Avala"),
        activity("november", Sport.RUN, 21.1, LocalDateTime.of(2026, 11, 2, 9, 0), "Polumaraton"),
        activity("lastYear", Sport.RUN, 42.2, LocalDateTime.of(2025, 4, 20, 9, 0), "Beogradski maraton", "Beograd"),
    )

    private fun ids(filter: ActivityFilter) = filter.apply(list, today, zone).map { it.id }

    @Test
    fun `no filter shows everything`() {
        assertTrue(ActivityFilter().isEmpty)
        assertEquals(list.map { it.id }, ids(ActivityFilter()))
    }

    @Test
    fun `text in any script finds title, note and place`() {
        assertEquals(listOf("today", "lastYear"), ids(ActivityFilter(query = "beograd")))
        assertEquals(listOf("today"), ids(ActivityFilter(query = "TRČANJE beograd")))
        assertEquals(listOf("monday"), ids(ActivityFilter(query = "novi sad")))
    }

    @Test
    fun `sport and distance`() {
        assertEquals(listOf("today", "november", "lastYear"), ids(ActivityFilter(sport = Sport.RUN)))
        assertEquals(listOf("today"), ids(ActivityFilter(distance = DistanceRange.FROM_5_TO_10)))
        assertEquals(listOf("sunday"), ids(ActivityFilter(distance = DistanceRange.FROM_10_TO_20)))
        assertEquals(listOf("monday", "november", "lastYear"), ids(ActivityFilter(distance = DistanceRange.OVER_20)))
    }

    @Test
    fun `periods follow the calendar, weeks start on Monday`() {
        assertEquals(listOf("today", "monday"), ids(ActivityFilter(period = Period.THIS_WEEK)))
        assertEquals(listOf("today", "monday", "sunday"), ids(ActivityFilter(period = Period.THIS_MONTH)))
        assertEquals(listOf("today", "monday", "sunday", "november"), ids(ActivityFilter(period = Period.THIS_YEAR)))
        assertEquals(listOf("lastYear"), ids(ActivityFilter(period = Period.LAST_YEAR)))
    }

    @Test
    fun `months group with their totals`() {
        val groups = groupByMonth(list, zone)
        assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11), YearMonth.of(2025, 4)), groups.map { it.month })
        val december = groups.first()
        assertEquals(3, december.activities.size)
        assertEquals(49_200.0, december.distanceM, 0.001)
        // run and ride count moving time, the hike its time without pauses
        assertEquals(3_000_000L + 3_000_000L + 3_500_000L, december.timeMs)
    }
}
