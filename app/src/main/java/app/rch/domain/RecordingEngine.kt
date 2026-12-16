package app.rch.domain

import kotlinx.serialization.Serializable

/**
 * One GPS fix together with the sensor values at that moment.
 *
 * [time] is in ms on the recording's clock (epoch ms, but advancing with the monotonic clock).
 * [steps] counts from the start of the recording; [baroAltM] is the barometric altitude.
 */
data class Sample(
    val time: Long,
    val lat: Double,
    val lon: Double,
    val accuracyM: Float,
    val speedMps: Float? = null,
    val gpsAltM: Double? = null,
    val baroAltM: Double? = null,
    val steps: Int? = null,
)

/** A kept fix; [segment] grows by one after every manual pause, and the route is not drawn across. */
data class TrackPoint(val sample: Sample, val segment: Int)

/** A manual pause; [end] is null while it lasts. */
@Serializable
data class PauseInterval(val start: Long, val end: Long?)

/** One split: [index] from 1, the full split length except for the last one. */
@Serializable
data class Split(val index: Int, val distanceM: Double, val movingMs: Long, val ascentM: Double)

/** Everything the recording screen, the notification and the summary show. */
data class RecordingStats(
    val distanceM: Double = 0.0,
    /** From start to now, pauses included. */
    val elapsedMs: Long = 0,
    /** Without manual pauses. */
    val activeMs: Long = 0,
    /** Without any pause and without standing still. */
    val movingMs: Long = 0,
    val manualPaused: Boolean = false,
    /** Running and cycling only: standing still pauses the recording. */
    val autoPaused: Boolean = false,
    val currentSpeed: Double? = null,
    val avgSpeed: Double? = null,
    val maxSpeed: Double? = null,
    val ascentM: Double = 0.0,
    val descentM: Double = 0.0,
    val altitudeM: Double? = null,
    val minAltM: Double? = null,
    val maxAltM: Double? = null,
    val steps: Int? = null,
    val cadence: Double? = null,
    val avgCadence: Double? = null,
    val splits: List<Split> = emptyList(),
) {
    /** The main timer: moving time where auto-pause works, otherwise time without manual pauses. */
    fun timerMs(sport: Sport): Long = if (sport.rules.autoPause) movingMs else activeMs
}

/**
 * The recording logic, without Android (SPEC §5): drops bad fixes, detects moving and standing,
 * and counts distance, time, ascent, splits, steps and cadence.
 *
 * The service feeds it live; after the app was killed, [replay] rebuilds it from the stored points.
 */
class RecordingEngine(
    val sport: Sport,
    val startTime: Long,
    val useBarometer: Boolean,
) {
    private val rules = sport.rules
    private var lastTime = startTime

    var manualPaused = false
        private set
    private var moving = true
    private var belowSince: Long? = null

    private var activeMs = 0L
    private var movingMs = 0L
    var distanceM = 0.0
        private set

    /** The point distance is measured from: it only moves on once the step is bigger than the noise. */
    private var anchor: LatLon? = null
    private var smooth: LatLon? = null
    private var lastAccepted: Sample? = null
    private val recentFixes = ArrayDeque<Sample>()

    /** Fixes older than the start or the last resume belong to the pause, not to the route. */
    private var notBefore = startTime
    private var segment = 0
    private val _points = mutableListOf<TrackPoint>()
    val points: List<TrackPoint> get() = _points

    private val altitude = AltitudeTracker(useBarometer, samplesPerWindow = (5_000 / rules.gpsIntervalMs).toInt().coerceAtLeast(3))

    private val jumped = mutableListOf<Sample>()
    private val distanceHistory = ArrayDeque<Pair<Long, Double>>()
    private val speedHistory = ArrayDeque<Pair<Long, Double>>()
    private val stepHistory = ArrayDeque<Pair<Long, Int>>()
    private var steps: Int? = null
    private val recentSpeeds = ArrayDeque<Double>()
    private var maxSpeed = 0.0

    private val splits = mutableListOf<Split>()
    private var movingAtLastDistance = 0L
    private var splitStartMoving = 0L
    private var splitStartAscent = 0.0

    /** Adds a fix; returns whether it was kept (and so belongs in the stored track). */
    fun onSample(s: Sample): Boolean {
        if (manualPaused || s.time < notBefore || s.accuracyM > MAX_ACCURACY_M) return false
        val prev = lastAccepted
        if (prev != null) {
            if (s.time <= prev.time) return false
            if (isJump(prev, s)) {
                // One far fix is a GPS error; several that agree with each other mean we really are there.
                val last = jumped.lastOrNull()
                if (last != null && isJump(last, s)) jumped.clear()
                jumped += s
                if (jumped.size < JUMP_CONFIRM_FIXES) return false
                relocate(segment + 1)
            }
        }
        jumped.clear()
        val speed = s.speedMps?.toDouble() ?: derivedSpeed(s)

        advance(s.time)
        updateMoving(s.time, speed)
        altitude.add(s.gpsAltM, s.baroAltM)
        s.steps?.let { count ->
            steps = count
            stepHistory.addLast(s.time to count)
            while (stepHistory.size > 2 && s.time - stepHistory.first().first > 60_000) stepHistory.removeFirst()
        }

        // Distance runs on a smoothed position, so GPS jitter doesn't zigzag the route longer.
        val prevSmooth = smooth
        val here = if (prevSmooth == null) LatLon(s.lat, s.lon) else LatLon(
            prevSmooth.lat + SMOOTHING * (s.lat - prevSmooth.lat),
            prevSmooth.lon + SMOOTHING * (s.lon - prevSmooth.lon),
        )
        smooth = here
        val a = anchor
        if (a == null) {
            anchor = here
        } else {
            val step = distanceM(a, here)
            if (step >= maxOf(MIN_STEP_M, s.accuracyM * 0.5)) {
                if (moving) addDistance(step)
                anchor = here
            }
        }

        if (moving) {
            distanceHistory.addLast(s.time to distanceM)
            trim(distanceHistory, s.time)
            if (s.speedMps != null) {
                speedHistory.addLast(s.time to speed)
                trim(speedHistory, s.time)
            }
            recentSpeeds.addLast(speed)
            if (recentSpeeds.size > 3) recentSpeeds.removeFirst()
            if (recentSpeeds.size == 3) maxSpeed = maxOf(maxSpeed, recentSpeeds.average())
        }

        lastAccepted = s
        recentFixes.addLast(s)
        _points += TrackPoint(s, segment)
        return true
    }

    /**
     * Speed when the fix has none (location from Wi-Fi or cell towers, often indoors): over the last
     * seconds, counting only the part of the move beyond the fix's error, so jitter is not walking.
     */
    private fun derivedSpeed(s: Sample): Double {
        while (recentFixes.isNotEmpty() && s.time - recentFixes.first().time > DERIVED_SPEED_WINDOW_MS) recentFixes.removeFirst()
        val base = recentFixes.firstOrNull() ?: return 0.0
        val seconds = (s.time - base.time) / 1000.0
        if (seconds <= 0) return 0.0
        return (distanceM(base.lat, base.lon, s.lat, s.lon) - s.accuracyM).coerceAtLeast(0.0) / seconds
    }

    /** For [replay]: a stored point, starting a new segment where the live recording did. */
    fun onStoredPoint(point: TrackPoint) {
        if (!manualPaused && point.segment > segment) relocate(point.segment)
        onSample(point.sample)
    }

    private fun isJump(from: Sample, to: Sample): Boolean {
        val jump = distanceM(from.lat, from.lon, to.lat, to.lon)
        val seconds = (to.time - from.time) / 1000.0
        return seconds <= 0 || (jump / seconds > rules.maxSpeed && jump > to.accuracyM + from.accuracyM)
    }

    /** Starts a new piece of route without adding the distance in between. */
    private fun relocate(newSegment: Int) {
        segment = newSegment
        anchor = null
        smooth = null
        lastAccepted = null
        recentFixes.clear()
        jumped.clear()
        distanceHistory.clear()
        speedHistory.clear()
        recentSpeeds.clear()
    }

    private fun <T> trim(history: ArrayDeque<Pair<Long, T>>, now: Long) {
        while (history.size > 2 && now - history.first().first > rules.currentWindowMs) history.removeFirst()
    }

    /** Moves the clock without a fix, so the timer runs while GPS is quiet. */
    fun tick(now: Long) = advance(now)

    /**
     * For imported files: the device kept no fixes until [until] because it stood still (its own
     * auto-pause). The time counts as standing, and the small move across the gap is not distance.
     */
    fun standStill(until: Long) {
        if (moving) {
            moving = false
            belowSince = null
            distanceHistory.clear()
            speedHistory.clear()
            recentSpeeds.clear()
        }
        advance(until)
    }

    fun pause(time: Long) {
        if (manualPaused) return
        advance(time)
        manualPaused = true
    }

    fun resume(time: Long) {
        if (!manualPaused) return
        advance(time)
        manualPaused = false
        notBefore = time
        relocate(segment + 1)
        moving = true
        belowSince = null
    }

    fun stats(): RecordingStats {
        val movingSeconds = movingMs / 1000.0
        val autoPaused = rules.autoPause && !moving && !manualPaused
        return RecordingStats(
            distanceM = distanceM,
            elapsedMs = lastTime - startTime,
            activeMs = activeMs,
            movingMs = movingMs,
            manualPaused = manualPaused,
            autoPaused = autoPaused,
            currentSpeed = if (manualPaused || autoPaused) null else currentSpeed(),
            avgSpeed = if (movingSeconds >= 1 && distanceM > 0) distanceM / movingSeconds else null,
            maxSpeed = maxSpeed.takeIf { it > 0 },
            ascentM = altitude.ascentM,
            descentM = altitude.descentM,
            altitudeM = altitude.currentM,
            minAltM = altitude.minM,
            maxAltM = altitude.maxM,
            steps = steps.takeIf { rules.countSteps },
            cadence = if (rules.countSteps && !manualPaused && !autoPaused) cadence() else null,
            avgCadence = steps?.takeIf { rules.countSteps && movingMs >= 60_000 }?.let { it / (movingMs / 60_000.0) },
            splits = splitsWithRemainder(),
        )
    }

    private fun advance(to: Long) {
        if (to <= lastTime) return
        val dt = to - lastTime
        if (!manualPaused) {
            activeMs += dt
            if (moving) movingMs += dt
        }
        lastTime = to
    }

    private fun updateMoving(time: Long, speed: Double) {
        if (moving) {
            if (speed < rules.stopBelow) {
                val since = belowSince ?: time.also { belowSince = it }
                if (time - since >= rules.stopDelayMs) {
                    moving = false
                    belowSince = null
                    distanceHistory.clear()
                    speedHistory.clear()
                    recentSpeeds.clear()
                }
            } else {
                belowSince = null
            }
        } else if (speed > rules.moveAbove) {
            moving = true
        }
    }

    private fun addDistance(step: Double) {
        val before = distanceM
        distanceM += step
        val length = rules.splitMeters.toDouble()
        while (distanceM >= (splits.size + 1) * length) {
            val boundary = (splits.size + 1) * length
            val fraction = ((boundary - before) / step).coerceIn(0.0, 1.0)
            val atBoundary = movingAtLastDistance + ((movingMs - movingAtLastDistance) * fraction).toLong()
            splits += Split(splits.size + 1, length, atBoundary - splitStartMoving, altitude.ascentM - splitStartAscent)
            splitStartMoving = atBoundary
            splitStartAscent = altitude.ascentM
        }
        movingAtLastDistance = movingMs
    }

    private fun splitsWithRemainder(): List<Split> {
        val rest = distanceM - splits.size * rules.splitMeters
        if (rest < MIN_LAST_SPLIT_M) return splits.toList()
        return splits + Split(splits.size + 1, rest, movingMs - splitStartMoving, altitude.ascentM - splitStartAscent)
    }

    /** GPS Doppler speed over the window when the phone gives it, otherwise distance over time. */
    private fun currentSpeed(): Double? {
        val history = if (speedHistory.size >= 2) speedHistory else null
        if (history != null) {
            val seconds = (history.last().first - history.first().first) / 1000.0
            return if (seconds >= rules.currentWindowMs / 4000.0) history.map { it.second }.average() else null
        }
        if (distanceHistory.size < 2) return null
        val (t0, d0) = distanceHistory.first()
        val (t1, d1) = distanceHistory.last()
        val seconds = (t1 - t0) / 1000.0
        return if (seconds >= rules.currentWindowMs / 2000.0) (d1 - d0) / seconds else null
    }

    private fun cadence(): Double? {
        if (stepHistory.size < 2) return null
        val (t1, s1) = stepHistory.last()
        val from = stepHistory.lastOrNull { t1 - it.first >= CADENCE_WINDOW_MS } ?: return null
        val minutes = (t1 - from.first) / 60_000.0
        return (s1 - from.second) / minutes
    }

    companion object {
        /** Steps shorter than this are GPS noise while standing (bigger with worse accuracy). */
        const val MIN_STEP_M = 4.0
        const val MIN_LAST_SPLIT_M = 10.0
        /** Weight of a new fix in the smoothed position. */
        private const val SMOOTHING = 0.4
        private const val CADENCE_WINDOW_MS = 15_000L
        /** This many fixes in a row that agree with each other, far from the route, are believed. */
        private const val JUMP_CONFIRM_FIXES = 5
        private const val DERIVED_SPEED_WINDOW_MS = 15_000L

        /** Rebuilds a recording from its stored points and manual pauses (after the app was killed). */
        fun replay(
            sport: Sport,
            startTime: Long,
            useBarometer: Boolean,
            points: List<TrackPoint>,
            pauses: List<PauseInterval>,
            until: Long,
        ): RecordingEngine {
            val engine = RecordingEngine(sport, startTime, useBarometer)
            val events = buildList<Pair<Long, () -> Unit>> {
                points.forEach { point -> add(point.sample.time to { engine.onStoredPoint(point) }) }
                pauses.forEach { p ->
                    add(p.start to { engine.pause(p.start) })
                    p.end?.let { end -> add(end to { engine.resume(end) }) }
                }
            }.sortedBy { it.first }
            events.forEach { it.second() }
            engine.tick(until)
            return engine
        }
    }
}

/** Calories as an estimate only: MET × weight × moving time (SPEC §5). Null without a weight. */
fun estimateCalories(sport: Sport, weightKg: Double?, movingMs: Long, distanceM: Double): Double? {
    if (weightKg == null || movingMs < 60_000) return null
    val hours = movingMs / 3_600_000.0
    val kmh = distanceM / 1000 / hours
    val met = when (sport) {
        Sport.RUN -> kmh.coerceIn(6.0, 19.0)
        Sport.RIDE -> when {
            kmh < 16 -> 4.0
            kmh < 19 -> 6.8
            kmh < 22 -> 8.0
            kmh < 25 -> 10.0
            kmh < 30 -> 12.0
            else -> 15.8
        }
        Sport.HIKE -> 6.0
    }
    return met * weightKg * hours
}
