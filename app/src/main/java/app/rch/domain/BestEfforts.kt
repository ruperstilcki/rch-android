package app.rch.domain

/**
 * The fastest stretch of a given length inside one activity (SPEC §8.1): a 5 km record can be any
 * 5 km of a 12 km run. A sliding window over the cumulative distance, in linear time per length.
 *
 * Time counts as on a race clock: standing at a traffic light counts, a manual pause does not (the
 * route has a new segment after each one, and nothing between segments counts).
 */
object BestEfforts {
    /** Bump when the computation changes, so stored efforts are computed again. */
    const val VERSION = 1

    /** Every length any sport has a record for, in meters: running and cycling together. */
    val DISTANCES = listOf(1_000, 5_000, 10_000, 20_000, 21_097, 40_000, 42_195, 100_000)

    /**
     * Fastest time in ms for each of [distances] that the track is long enough for. The distance
     * between fixes is scaled to [totalM], the activity's own distance, as in the charts.
     */
    fun compute(points: List<TrackPoint>, totalM: Double, distances: List<Int> = DISTANCES): Map<Int, Long> {
        if (points.size < 2) return emptyMap()
        val d = ActivityCharts.distances(points, totalM)
        val t = LongArray(points.size)
        for (i in 1 until points.size) {
            val dt = points[i].sample.time - points[i - 1].sample.time
            t[i] = t[i - 1] + if (points[i].segment == points[i - 1].segment && dt > 0) dt else 0
        }
        val result = mutableMapOf<Int, Long>()
        for (target in distances) {
            fastest(d, t, target.toDouble())?.let { result[target] = it }
        }
        return result
    }

    private fun fastest(d: DoubleArray, t: LongArray, target: Double): Long? {
        val n = d.size
        if (d[n - 1] + 1e-6 < target) return null
        var best = Long.MAX_VALUE
        var i = 0
        for (j in 1 until n) {
            // The latest start that still leaves the whole length before j.
            while (i + 1 < j && d[j] - d[i + 1] >= target) i++
            if (d[j] - d[i] + 1e-6 < target) continue
            // Start inside the step from i to i + 1, exactly target meters before j.
            val start = d[j] - target
            val step = if (i + 1 <= j) d[i + 1] - d[i] else 0.0
            val fraction = if (step > 0) ((start - d[i]) / step).coerceIn(0.0, 1.0) else 0.0
            val startTime = t[i] + fraction * (t[i + 1] - t[i])
            val ms = Math.round(t[j] - startTime)
            if (ms in 1 until best) best = ms
        }
        return best.takeIf { it != Long.MAX_VALUE }
    }

    /** Encodes efforts for the database: "1000:312000,5000:1650000". */
    fun encode(efforts: Map<Int, Long>): String =
        efforts.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value}" }

    fun decode(text: String): Map<Int, Long> =
        if (text.isBlank()) emptyMap() else text.split(',').mapNotNull { part ->
            val (k, v) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            val key = k.toIntOrNull() ?: return@mapNotNull null
            val value = v.toLongOrNull() ?: return@mapNotNull null
            key to value
        }.toMap()
}
