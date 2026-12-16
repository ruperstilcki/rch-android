package app.rch.domain

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

private const val EARTH_RADIUS_M = 6_371_008.8

/** Great-circle distance in meters (haversine). */
fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).let { it * it } +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).let { it * it }
    return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

fun distanceM(a: LatLon, b: LatLon): Double = distanceM(a.lat, a.lon, b.lat, b.lon)

/**
 * Douglas-Peucker simplification: keeps the shape of a route within [toleranceM], for the map and
 * the stored route. Uses a flat projection, which is exact enough at route scale.
 */
fun simplify(points: List<LatLon>, toleranceM: Double): List<LatLon> {
    if (points.size < 3) return points
    val keep = BooleanArray(points.size)
    keep[0] = true
    keep[points.lastIndex] = true
    val stack = ArrayDeque<Pair<Int, Int>>()
    stack.addLast(0 to points.lastIndex)
    val mPerDegLat = 111_320.0
    val mPerDegLon = mPerDegLat * cos(Math.toRadians(points[0].lat))
    while (stack.isNotEmpty()) {
        val (first, last) = stack.removeLast()
        val a = points[first]
        val b = points[last]
        val bx = (b.lon - a.lon) * mPerDegLon
        val by = (b.lat - a.lat) * mPerDegLat
        val len2 = bx * bx + by * by
        var maxDist = -1.0
        var index = -1
        for (i in first + 1 until last) {
            val px = (points[i].lon - a.lon) * mPerDegLon
            val py = (points[i].lat - a.lat) * mPerDegLat
            val t = if (len2 == 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
            val dx = px - t * bx
            val dy = py - t * by
            val d = sqrt(dx * dx + dy * dy)
            if (d > maxDist) {
                maxDist = d
                index = i
            }
        }
        if (maxDist > toleranceM && index > 0) {
            keep[index] = true
            stack.addLast(first to index)
            stack.addLast(index to last)
        }
    }
    return points.filterIndexed { i, _ -> keep[i] }
}
