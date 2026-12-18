package app.rch.debug

import app.rch.data.local.ActivityEntity
import app.rch.data.local.ActivityStatus
import app.rch.domain.LatLon
import app.rch.domain.Polyline
import app.rch.domain.Sport
import app.rch.domain.Split
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Made-up history for the debug preview screen (debug builds only): about two years of runs, rides
 * and hikes around Belgrade, with routes, so the screens can be seen and photographed without an
 * account. Nothing here is ever written to a database or sent anywhere.
 */
object DemoData {
    class Demo(val activities: List<ActivityEntity>, val efforts: Map<String, Map<Int, Long>>)

    private data class Place(val name: String, val center: LatLon, val bearing: Double, val aspect: Double)

    private val runPlaces = listOf(
        Place("Ada Ciganlija", LatLon(44.7862, 20.4085), 108.0, 0.18),
        Place("Ušće", LatLon(44.8165, 20.4395), 40.0, 0.45),
        Place("Zemun", LatLon(44.8455, 20.4105), 150.0, 0.35),
        Place("Kalemegdan", LatLon(44.8225, 20.4505), 60.0, 0.6),
    )
    private val ridePlaces = listOf(
        Place("Beograd", LatLon(44.8300, 20.4000), 125.0, 0.12),
        Place("Avala", LatLon(44.7300, 20.4900), 20.0, 0.3),
        Place("Fruška gora", LatLon(45.1550, 19.8300), 95.0, 0.25),
    )
    private val hikePlaces = listOf(
        Place("Avala", LatLon(44.6896, 20.5150), 0.0, 0.7),
        Place("Kosmaj", LatLon(44.4690, 20.5620), 30.0, 0.6),
        Place("Rtanj", LatLon(43.7765, 21.8930), 70.0, 0.5),
        Place("Fruška gora", LatLon(45.1580, 19.7300), 100.0, 0.45),
    )

    fun create(today: LocalDate, zone: ZoneId = ZoneId.of("Europe/Belgrade"), seed: Int = 11): Demo {
        val r = Random(seed)
        val list = mutableListOf<ActivityEntity>()
        val efforts = mutableMapOf<String, Map<Int, Long>>()
        var day = today.minusDays(640)
        var n = 0
        while (day <= today) {
            val weekend = day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY
            val summer = day.monthValue in 4..10
            // Fitter as time goes on: pace improves by ~8 % over the two years.
            val fitness = 1.0 + 0.08 * (1 - day.until(today).toTotalMonths().coerceAtMost(21) / 21.0)
            val roll = r.nextDouble()
            val sport: Sport? = when {
                day == today -> null
                day == today.minusDays(1) -> Sport.RUN
                weekend && summer && roll < 0.55 -> Sport.RIDE
                weekend && roll < 0.75 && day.dayOfMonth % 9 < 3 -> Sport.HIKE
                !weekend && roll < 0.5 -> Sport.RUN
                weekend && roll < 0.25 -> Sport.RUN
                else -> null
            }
            if (sport != null) {
                val id = "demo-${n++}"
                val (km, speed, place) = when (sport) {
                    Sport.RUN -> {
                        val km = when {
                            day == today.minusDays(1) -> 10.02
                            r.nextDouble() < 0.05 -> 21.1 + r.nextDouble() * 0.3
                            day == LocalDate.of(today.year, 4, 20) -> 42.4
                            else -> 4.5 + r.nextDouble() * 8.0
                        }
                        Triple(km, (2.85 + r.nextDouble() * 0.45) * fitness / (1 + km / 120), runPlaces[r.nextInt(runPlaces.size)])
                    }
                    Sport.RIDE -> Triple(18.0 + r.nextDouble() * 65, (6.3 + r.nextDouble() * 1.6) * fitness, ridePlaces[r.nextInt(ridePlaces.size)])
                    Sport.HIKE -> Triple(7.5 + r.nextDouble() * 9, (1.05 + r.nextDouble() * 0.25), hikePlaces[r.nextInt(hikePlaces.size)])
                }
                val hour = when (sport) {
                    Sport.RUN -> if (r.nextBoolean()) 7 else 18
                    Sport.RIDE -> 9
                    Sport.HIKE -> 8
                }
                val start = day.atTime(LocalTime.of(hour, r.nextInt(50))).atZone(zone).toInstant().toEpochMilli()
                val meters = km * 1000
                val moving = (meters / speed * 1000).toLong()
                val ascent = when (sport) {
                    Sport.RUN -> 10.0 + r.nextDouble() * 60
                    Sport.RIDE -> meters / 1000 * (4 + r.nextDouble() * 9)
                    Sport.HIKE -> 350.0 + r.nextDouble() * 650
                }
                val maxAlt = when (sport) {
                    Sport.HIKE -> if (place.name == "Rtanj") 1_565.0 else 350.0 + r.nextDouble() * 300
                    else -> 80.0 + r.nextDouble() * 60
                }
                val split = if (sport == Sport.RIDE) 5_000 else 1_000
                val splits = (0 until (meters / split).toInt() + 1).map { i ->
                    val d = minOf(split.toDouble(), meters - i * split)
                    Split(i + 1, d, (d / (speed * (0.96 + r.nextDouble() * 0.08)) * 1000).toLong(), r.nextDouble() * 15)
                }.filter { it.distanceM > 0 }
                list += ActivityEntity(
                    id = id,
                    sport = sport.key,
                    status = ActivityStatus.SAVED,
                    startTime = start,
                    zoneId = zone.id,
                    endTime = start + moving + 300_000,
                    elapsedMs = moving + 300_000,
                    activeMs = moving + 120_000,
                    movingMs = moving,
                    distanceM = meters,
                    ascentM = ascent,
                    descentM = ascent,
                    minAltM = 75.0,
                    maxAltM = maxAlt,
                    avgSpeed = speed,
                    maxSpeed = speed * 1.35,
                    steps = if (sport == Sport.RIDE) null else (moving / 1000 * if (sport == Sport.RUN) 2.8 else 1.7).toInt(),
                    title = title(sport, hour),
                    place = place.name,
                    source = if (day < today.minusDays(120)) ActivityEntity.SOURCE_STRAVA else ActivityEntity.SOURCE_RECORDED,
                    splits = splits,
                    updatedAt = start,
                    dirty = false,
                    route = Polyline.encode(route(place, meters, r)),
                )
                if (sport != Sport.HIKE) {
                    efforts[id] = listOf(1_000, 5_000, 10_000, 20_000, 21_097, 40_000, 42_195, 100_000)
                        .filter { it <= meters }
                        .associateWith { d -> (d / (speed * (1.0 + 0.06 * r.nextDouble() * (1 - d / meters))) * 1000).toLong() }
                } else {
                    efforts[id] = emptyMap()
                }
            }
            day = day.plusDays(1)
        }
        return Demo(list.sortedByDescending { it.startTime }, efforts)
    }

    private fun title(sport: Sport, hour: Int) = when (sport) {
        Sport.RUN -> if (hour < 12) "Morning run" else "Evening run"
        Sport.RIDE -> "Morning ride"
        Sport.HIKE -> "Morning hike"
    }

    /** A loop of about [meters] around the place: an ellipse along its bearing, with a little wobble. */
    private fun route(place: Place, meters: Double, r: Random): List<LatLon> {
        val laps = if (meters > 12_000 && place.aspect < 0.2) 1 else 1
        val perimeterFactor = 2 * PI * kotlin.math.sqrt((1 + place.aspect * place.aspect) / 2)
        val a = meters / laps / perimeterFactor
        val b = a * place.aspect
        val phase = r.nextDouble() * 2 * PI
        val count = 240
        val theta = Math.toRadians(place.bearing)
        val mPerLat = 111_195.0
        val mPerLon = mPerLat * cos(Math.toRadians(place.center.lat))
        return (0..count).map { i ->
            val t = 2 * PI * i / count
            val wobble = 1 + 0.06 * sin(5 * t + phase) + 0.03 * sin(11 * t)
            val x = a * cos(t) * wobble
            val y = b * sin(t) * wobble
            val east = x * sin(theta) + y * cos(theta)
            val north = x * cos(theta) - y * sin(theta)
            LatLon(place.center.lat + north / mPerLat, place.center.lon + east / mPerLon)
        }
    }
}
