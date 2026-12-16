package app.rch.domain

import kotlin.random.Random

/**
 * Builds GPS tracks for tests: a straight route north, one fix per [intervalMs], with seeded noise
 * on position and altitude, as a phone would record it. Position error drifts slowly, as real GPS
 * error does, instead of jumping independently between fixes.
 */
class TrackSimulator(
    private val intervalMs: Long = 1_000,
    private val positionNoiseM: Double = 3.0,
    private val altitudeNoiseM: Double = 0.0,
    /** False for fixes without speed, as from Wi-Fi location indoors. */
    private val doppler: Boolean = true,
    seed: Int = 7,
    private val start: Long = 1_800_000_000_000,
) {
    private val random = Random(seed)
    private var northM = 0.0
    private var eastM = 0.0
    /** Direction of travel, degrees clockwise from north. */
    private var heading = 0.0
    private var altitudeM = 100.0
    private var time = start
    private var steps = 0.0
    private var errorNorth = 0.0
    private var errorEast = 0.0
    /** How much of the error stays from one fix to the next (0.9 per second). */
    private val keep = Math.pow(0.9, intervalMs / 1000.0)
    val samples = mutableListOf<Sample>()

    val now: Long get() = time

    /** Moves for [seconds] at [speedMps], climbing [climbM] in total, at [cadence] steps per minute. */
    fun move(
        seconds: Int,
        speedMps: Double,
        climbM: Double = 0.0,
        cadence: Double = 0.0,
        accuracyM: Float = 5f,
        turnDegPerSecond: Double = 0.0,
    ): TrackSimulator {
        val fixes = (seconds * 1000 / intervalMs).toInt()
        repeat(fixes) {
            time += intervalMs
            // advance in small sub-steps so a curve is a curve, not a polygon
            repeat(10) {
                heading += turnDegPerSecond * intervalMs / 10_000
                val step = speedMps * intervalMs / 10_000
                northM += step * kotlin.math.cos(Math.toRadians(heading))
                eastM += step * kotlin.math.sin(Math.toRadians(heading))
            }
            altitudeM += climbM / fixes
            steps += cadence * intervalMs / 60_000
            samples += fix(speedMps, accuracyM)
        }
        return this
    }

    /** Turns on the spot, as at a street corner. */
    fun turn(degrees: Double): TrackSimulator {
        heading += degrees
        return this
    }

    /** Stands still for [seconds]: the position only wanders with the noise. */
    fun stand(seconds: Int) = move(seconds, 0.0)

    /** No fixes for [seconds] (manual pause, tunnel). */
    fun silence(seconds: Int): TrackSimulator {
        time += seconds * 1000L
        return this
    }

    /** One far-off fix, as GPS sometimes gives. */
    fun spike(offsetM: Double): TrackSimulator {
        time += intervalMs
        samples += fix(0.0, 5f).let { it.copy(lat = it.lat + offsetM / M_PER_DEG) }
        return this
    }

    private fun fix(speedMps: Double, accuracyM: Float): Sample {
        val fresh = kotlin.math.sqrt(1 - keep * keep) * positionNoiseM
        errorNorth = keep * errorNorth + fresh * random.nextGaussian()
        errorEast = keep * errorEast + fresh * random.nextGaussian()
        val dn = errorNorth
        val de = errorEast
        val lat = BASE_LAT + (northM + dn) / M_PER_DEG
        val lon = BASE_LON + (eastM + de) / (M_PER_DEG * kotlin.math.cos(Math.toRadians(BASE_LAT)))
        val speed = (speedMps + random.nextGaussian() * 0.15).coerceAtLeast(0.0).toFloat()
        return Sample(
            time = time,
            lat = lat,
            lon = lon,
            accuracyM = accuracyM,
            speedMps = speed.takeIf { doppler },
            gpsAltM = altitudeM + random.nextGaussian() * altitudeNoiseM,
            baroAltM = null,
            steps = steps.toInt(),
        )
    }

    fun engine(sport: Sport, useBarometer: Boolean = false): RecordingEngine =
        RecordingEngine(sport, start, useBarometer).also { e -> samples.forEach(e::onSample); e.tick(time) }

    private fun Random.nextGaussian(): Double {
        // Box-Muller
        val u1 = nextDouble().coerceAtLeast(1e-12)
        val u2 = nextDouble()
        return kotlin.math.sqrt(-2 * kotlin.math.ln(u1)) * kotlin.math.cos(2 * Math.PI * u2)
    }

    companion object {
        const val BASE_LAT = 44.8
        const val BASE_LON = 20.45
        /** Meters per degree of latitude on the sphere [distanceM] uses. */
        const val M_PER_DEG = 111_195.08
    }
}
