package app.rch.domain

/** One line of a chart: [x] in kilometers along the route, [y] in the chart's unit. */
class Series(val x: DoubleArray, val y: DoubleArray) {
    val size: Int get() = x.size

    /** The value at [km], from the nearest point. */
    fun at(km: Double): Double? = indexAt(km)?.let { y[it] }

    /** The nearest point to [km]. */
    fun indexAt(km: Double): Int? {
        if (size == 0) return null
        var lo = 0
        var hi = size - 1
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (x[mid] < km) lo = mid + 1 else hi = mid
        }
        return if (lo > 0 && km - x[lo - 1] < x[lo] - km) lo - 1 else lo
    }
}

/**
 * The detail screen's charts (SPEC §6): altitude and speed along the distance, from the full track.
 * The distance between fixes is scaled to the activity's own distance, so the charts end where
 * the numbers say, even though raw fixes zigzag a little longer.
 */
object ActivityCharts {
    private const val MAX_POINTS = 400

    /** Distance from the start at each point, in meters; pauses add nothing. */
    fun distances(points: List<TrackPoint>, totalM: Double): DoubleArray {
        val d = DoubleArray(points.size)
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            d[i] = d[i - 1] + if (a.segment == b.segment) distanceM(a.sample.lat, a.sample.lon, b.sample.lat, b.sample.lon) else 0.0
        }
        val raw = d.lastOrNull() ?: 0.0
        if (raw > 0 && totalM > 0) for (i in d.indices) d[i] *= totalM / raw
        return d
    }

    /**
     * Altitude in meters: the barometer's shape at the GPS level where both are there, otherwise
     * GPS, smoothed a little. Null without enough altitudes.
     */
    fun elevation(points: List<TrackPoint>, totalM: Double): Series? {
        val d = distances(points, totalM)
        val baro = points.count { it.sample.baroAltM != null }
        val useBaro = baro >= points.size / 2 && baro >= 2
        val offset = if (useBaro) {
            val both = points.filter { it.sample.baroAltM != null && it.sample.gpsAltM != null }
            if (both.isEmpty()) 0.0 else both.sumOf { it.sample.gpsAltM!! - it.sample.baroAltM!! } / both.size
        } else 0.0
        val xs = ArrayList<Double>(points.size)
        val ys = ArrayList<Double>(points.size)
        points.forEachIndexed { i, p ->
            val alt = if (useBaro) p.sample.baroAltM?.plus(offset) else p.sample.gpsAltM
            if (alt != null) {
                xs += d[i]
                ys += alt
            }
        }
        if (xs.size < 2) return null
        return thin(xs.toDoubleArray(), smooth(ys.toDoubleArray(), 5))
    }

    /**
     * Speed in m/s, each over the last [windowMs] of the same piece of route, so GPS jitter
     * evens out. The first seconds of each piece are left out.
     */
    fun speed(points: List<TrackPoint>, totalM: Double, windowMs: Long = 30_000): Series? {
        val d = distances(points, totalM)
        val xs = ArrayList<Double>(points.size)
        val ys = ArrayList<Double>(points.size)
        var j = 0
        for (i in points.indices) {
            if (i == 0 || points[i].segment != points[i - 1].segment) j = i
            while (points[i].sample.time - points[j].sample.time > windowMs) j++
            val dt = (points[i].sample.time - points[j].sample.time) / 1000.0
            if (dt < windowMs / 3000.0) continue
            xs += d[i]
            ys += (d[i] - d[j]) / dt
        }
        if (xs.size < 2) return null
        return thin(xs.toDoubleArray(), ys.toDoubleArray())
    }

    private fun smooth(y: DoubleArray, radius: Int): DoubleArray = DoubleArray(y.size) { i ->
        val from = maxOf(0, i - radius)
        val to = minOf(y.size - 1, i + radius)
        var sum = 0.0
        for (k in from..to) sum += y[k]
        sum / (to - from + 1)
    }

    /** At most [MAX_POINTS], each the average of its stretch of route; x goes to kilometers. */
    private fun thin(xM: DoubleArray, y: DoubleArray): Series {
        if (xM.size <= MAX_POINTS) return Series(DoubleArray(xM.size) { xM[it] / 1000 }, y)
        val outX = DoubleArray(MAX_POINTS)
        val outY = DoubleArray(MAX_POINTS)
        val per = xM.size.toDouble() / MAX_POINTS
        for (b in 0 until MAX_POINTS) {
            val from = (b * per).toInt()
            val to = minOf(xM.size, ((b + 1) * per).toInt()).coerceAtLeast(from + 1)
            var sx = 0.0
            var sy = 0.0
            for (k in from until to) {
                sx += xM[k]
                sy += y[k]
            }
            outX[b] = sx / (to - from) / 1000
            outY[b] = sy / (to - from)
        }
        return Series(outX, outY)
    }
}

/** Round axis steps: 1, 2 or 5 times a power of ten, giving about [count] ticks over the range. */
fun niceTicks(min: Double, max: Double, count: Int = 4): List<Double> {
    if (!(max > min)) return listOf(min)
    val rough = (max - min) / count
    val power = Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(rough)))
    val step = listOf(1.0, 2.0, 5.0, 10.0).map { it * power }.first { it >= rough }
    val first = kotlin.math.ceil(min / step) * step
    return generateSequence(first) { it + step }.takeWhile { it <= max + step * 1e-9 }.toList()
}

/** A chart's y range and where its gridlines go. [inverted] puts low values at the top. */
data class Axis(val min: Double, val max: Double, val ticks: List<Double>, val inverted: Boolean = false)

object ChartAxes {
    private const val MIN_ELEVATION_SPAN_M = 30.0
    private val PACE_STEPS_S = listOf(10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0)

    /** 30:00 /km: slower than a steep hike is standing, and stays at the chart's edge. */
    private const val SLOWEST_PACE_S = 1_800.0

    /** Meters, from round numbers around the lowest and highest point; a flat route stays flat. */
    fun elevation(y: DoubleArray): Axis {
        var lo = y.min()
        var hi = y.max()
        if (hi - lo < MIN_ELEVATION_SPAN_M) {
            val mid = (lo + hi) / 2
            lo = mid - MIN_ELEVATION_SPAN_M / 2
            hi = mid + MIN_ELEVATION_SPAN_M / 2
        }
        return rounded(lo, hi, niceStep(hi - lo, 3))
    }

    /**
     * Seconds per kilometer, faster at the top as runners read it. Stops and the slowest few
     * percent fall outside, so one walk to the bench does not flatten the rest.
     */
    fun pace(secondsPerKm: DoubleArray): Axis {
        val lo = minOf(percentile(secondsPerKm, 0.02), SLOWEST_PACE_S - 60)
        val hi = maxOf(minOf(percentile(secondsPerKm, 0.95), SLOWEST_PACE_S), lo + 60)
        val step = PACE_STEPS_S.firstOrNull { it >= (hi - lo) / 3 } ?: PACE_STEPS_S.last()
        return rounded(lo, hi, step).copy(inverted = true)
    }

    /** Km/h from zero, so the bars of speed are honest; the fastest few seconds may stick out. */
    fun speed(kmh: DoubleArray): Axis {
        val hi = maxOf(percentile(kmh, 0.99) * 1.05, 5.0)
        return rounded(0.0, hi, niceStep(hi, 3))
    }

    /** Pace in seconds per kilometer from speed in m/s; standing still counts as very slow. */
    fun paceOf(speed: Series): Series = Series(speed.x, DoubleArray(speed.size) { 1000 / maxOf(speed.y[it], 0.3) })

    private fun rounded(lo: Double, hi: Double, step: Double): Axis {
        val min = kotlin.math.floor(lo / step) * step
        val max = maxOf(kotlin.math.ceil(hi / step) * step, min + step)
        val ticks = generateSequence(min) { it + step }.takeWhile { it <= max + step * 1e-9 }.toList()
        return Axis(min, max, ticks)
    }

    private fun niceStep(span: Double, count: Int): Double {
        val rough = span / count
        val power = Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(rough)))
        return listOf(1.0, 2.0, 5.0, 10.0).map { it * power }.first { it >= rough }
    }

    private fun percentile(values: DoubleArray, p: Double): Double {
        val sorted = values.sorted()
        return sorted[((sorted.size - 1) * p).toInt()]
    }
}
