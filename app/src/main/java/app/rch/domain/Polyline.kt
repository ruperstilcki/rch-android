package app.rch.domain

/**
 * Google's encoded polyline (precision 5, about 1 m): a short text form of a route, stored with
 * every activity for the list's mini maps and the map before the full track is downloaded (SPEC §11).
 */
object Polyline {
    private const val FACTOR = 1e5

    fun encode(points: List<LatLon>): String {
        val out = StringBuilder(points.size * 6)
        var lastLat = 0L
        var lastLon = 0L
        for (p in points) {
            val lat = Math.round(p.lat * FACTOR)
            val lon = Math.round(p.lon * FACTOR)
            write(out, lat - lastLat)
            write(out, lon - lastLon)
            lastLat = lat
            lastLon = lon
        }
        return out.toString()
    }

    /** The points of an encoded line; stops at the first malformed character. */
    fun decode(text: String): List<LatLon> {
        val points = ArrayList<LatLon>(text.length / 4)
        var i = 0
        var lat = 0L
        var lon = 0L
        while (i < text.length) {
            val (dLat, afterLat) = read(text, i) ?: break
            val (dLon, afterLon) = read(text, afterLat) ?: break
            lat += dLat
            lon += dLon
            points += LatLon(lat / FACTOR, lon / FACTOR)
            i = afterLon
        }
        return points
    }

    private fun write(out: StringBuilder, value: Long) {
        var v = if (value < 0) (value shl 1).inv() else value shl 1
        while (v >= 0x20) {
            out.append(((0x20 or (v and 0x1f).toInt()) + 63).toChar())
            v = v shr 5
        }
        out.append((v + 63).toInt().toChar())
    }

    private fun read(text: String, start: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var i = start
        while (true) {
            if (i >= text.length || shift > 60) return null
            val b = text[i++].code - 63
            if (b < 0) return null
            result = result or ((b and 0x1f).toLong() shl shift)
            shift += 5
            if (b < 0x20) break
        }
        val value = if (result and 1L != 0L) (result shr 1).inv() else result shr 1
        return value to i
    }
}

/**
 * The route stored with an activity: the track thinned to what a small map needs, as a polyline.
 * Pauses are joined; the full track keeps them apart.
 */
fun routeOf(points: List<TrackPoint>, maxPoints: Int = 1_500): String {
    val line = points.map { LatLon(it.sample.lat, it.sample.lon) }
    if (line.size < 2) return Polyline.encode(line)
    var tolerance = 5.0
    var thin = simplify(line, tolerance)
    while (thin.size > maxPoints) {
        tolerance *= 2
        thin = simplify(line, tolerance)
    }
    return Polyline.encode(thin)
}
