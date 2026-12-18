package app.rch.domain

/**
 * The privacy zone of shared images (SPEC §9): the route is not drawn this close to where it
 * starts and ends, so a picture of a run from home does not show the home.
 */
object RoutePrivacy {

    /** What is left of [route] to draw, and whether anything was taken away. */
    data class Visible(val route: List<List<LatLon>>, val trimmed: Boolean) {
        val isEmpty: Boolean get() = route.none { it.size >= 2 }
    }

    /**
     * Drops every point within [radiusM] of the first or the last point of [route], wherever the
     * route passes: a loop that goes by the start again is cut there too. Where points are dropped
     * in the middle of a segment, it is split in two. The line is not drawn to the edge of the
     * circle, because ends on one circle would give its center away.
     */
    fun hideEnds(route: List<List<LatLon>>, radiusM: Int): Visible {
        val start = route.firstOrNull { it.isNotEmpty() }?.first()
        val end = route.lastOrNull { it.isNotEmpty() }?.last()
        if (radiusM <= 0 || start == null || end == null) {
            return Visible(route.filter { it.size >= 2 }, trimmed = false)
        }
        val out = mutableListOf<List<LatLon>>()
        var trimmed = false
        for (segment in route) {
            var run = mutableListOf<LatLon>()
            for (p in segment) {
                if (distanceM(p, start) < radiusM || distanceM(p, end) < radiusM) {
                    trimmed = true
                    if (run.size >= 2) out += run
                    run = mutableListOf()
                } else {
                    run += p
                }
            }
            if (run.size >= 2) out += run
        }
        return Visible(out, trimmed)
    }
}
